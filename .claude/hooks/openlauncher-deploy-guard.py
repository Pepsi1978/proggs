#!/usr/bin/env python3
"""openlauncher-deploy-guard: PreToolUse-Wächter (Bash, PowerShell), erzwingt den vorgeschriebenen Deploy-Weg für den OpenLauncher.

Hintergrund: Vor Einführung von update-launcher.ps1 wurde mehrfach die ALTE EXE gestartet und als neue Version gemeldet: Frank sah
seine Verbesserungen nicht, der Agent behauptete "das ist die neue". Das Skript prüft den Build-Exit-Code, prüft, dass eine neue
Datei entstand, und erkennt einen sofortigen Absturz. Von Hand (Stop-Process + dotnet build + Start-Process) fehlen genau diese
Prüfungen. Der Wächter blockt deshalb Bauen, Beenden und Starten des Launchers von Hand. Nur-Lese-Befehle (Get-Process, Get-Item,
Test-Path) bleiben frei, damit die Versionsprüfung nach dem Deploy möglich ist.

Eine Logik für Windows und Mac (bis 22.12.2026 doppelt in .ps1 und .sh, die jetzt nur noch hierher weiterreichen). Windows
bestimmt seitdem das wirkliche Ziel: beim Bau das Projekt, beim Beenden und Starten den Launcher-Prozess bzw. seine EXE. Vorher
genügte das Wort OpenLauncher irgendwo im Befehl; alle 5 Sperren vom 12. bis 22.12.2026 waren dadurch Fehlalarme (M30).
Bleibt das Ziel unklar (Variable nicht auflösbar), gilt weiter: im Zweifel blocken.

Notausstieg: Der Marker "guard-aus" im Befehl lässt ihn durch; er steht dann sichtbar im Befehl.
Protokoll: Block per permissionDecision=deny und exit 0 (claude-hooks.md 1.6), stdin per Python statt jq (16.2).
Fail-open: Unlesbare Eingabe oder ein Fehler hier darf die Arbeit nie blockieren.
"""
import json
import os
import re
import sys

# update-launcher zählt nur als echter Skriptaufruf (Befehlsanfang, -File, &, pwsh/bash), nicht als Text irgendwo im Befehl.
SKRIPT_AUFRUF = re.compile(r'(?:^|[;&|\n(]\s*|-File\s+|&\s*|\b(?:pwsh|powershell|bash|sh|zsh)(?:\s+-\S+)*\s+)["\']?[^\s;&|"\']*update-launcher\.(?:ps1|sh)\b', re.I)
HEREDOC = re.compile(r"(?<!<)<<(?!<)(-?)\s*['\"]?([A-Za-z_]\w*)['\"]?[^\n]*\n")
SHELL_ZEILE = re.compile(r'(?:^|[\s|;&(])(?:bash|sh|zsh|pwsh|powershell)(?:\.exe)?(?:\s|$)', re.I)


def heredoc_daten(c, daten):
    """Spannen (start, stop) der Heredoc-Inhalte, für deren Zeile daten(zeile) wahr ist; ohne Endmarker bis zum Befehlsende."""
    spannen, pos = [], 0
    while True:
        m = HEREDOC.search(c, pos)
        if not m:
            return spannen
        ende = re.compile(r'(?m)^' + (r'\t*' if m.group(1) else '') + re.escape(m.group(2)) + r'[ \t]*$').search(c, m.end())
        stop = ende.start() if ende else len(c)
        if daten(c[c.rfind('\n', 0, m.start()) + 1:m.end()]):
            spannen.append((m.end(), stop))
        pos = ende.end() if ende else len(c)


# ---------------------------------------------------------------- Mac
def mac_treffer(command):
    """Der Mac-Launcher ist die App "OpenLauncher.app" (Prozess OpenLauncher, Bundle de.frank.OpenLauncher, Quellen in OpenLauncherMac,
    gebaut per build.sh mit swiftc); geprüft am 19.11.2026 an den echten Mac-Verläufen. Frei bleiben: build.sh allein (Kompilier-
    Check), dotnet build der Windows-Fassung zur Probe, open -R (zeigt nur im Finder), Lesen. Jedes Teilstück einzeln; Text in
    Anführungszeichen längengleich ausgeblendet, damit Pfade in Anführungszeichen aus dem Original gelesen werden."""
    # Heredoc-Daten, die cat/tee nur in eine Datei schreiben (Doku, Testskript), sind kein Handgriff (Review 19.11.2026).
    def nur_datei(z):
        return re.search(r'\b(cat|tee)\b', z) and not re.search(r'(?:^|[\s|;&(])(?:bash|sh|zsh)(?:\s|$)', z)
    for a, b in reversed(heredoc_daten(command, nur_datei)):
        command = command[:a] + command[b:]
    maskiert = re.sub(r'"(?:[^"\\]|\\.)*"|\'[^\']*\'', lambda m: m.group(0)[0] + '_' * (len(m.group(0)) - 2) + m.group(0)[-1], command)
    app = r'OpenLauncher(?:Mac)?'
    verbote = [
        (r'killall(?:\s+-\S+)*(?:\s+\S+)*\s+' + app + r'(?=\s|$)', 'Beenden'),
        (r'pkill\b.*\b' + app + r'(?:\.app\b|(?=\s|$))', 'Beenden'),
        (r'osascript\b(?=.*\bquit\b)(?=.*(?:\bde\.frank\.OpenLauncher\b|\bapp(?:lication)?\s+OpenLauncher\b))', 'Beenden'),
        (r'open(?!.*\s-\w*R)(?:\s+-\S+)*\s+(?:\S*/)?' + app + r'\.app/?(?=\s|$)', 'Starten'),
        (r'open\b.*\s-\w*a\s+' + app + r'(?:\.app)?(?=\s|$)|open\b.*\s-\w*b\s+de\.frank\.OpenLauncher(?=\s|$)', 'Starten'),
        (r'\S*OpenLauncher\.app/Contents/MacOS/OpenLauncher(?=\s|$)', 'Starten'),
    ]
    treffer = []
    for t in re.finditer(r'[^;&|\n()`]+', maskiert):
        stueck = command[t.start():t.end()]
        stueck = re.sub(r'OpenLauncher[\\/]+Profiles\S*|OpenLauncherServer\S*', '', stueck)
        stueck = re.sub(r'\\?["\']', '', stueck).strip()
        stueck = re.sub(r'^(?:\{\s*|!\s*|(?:if|while|until|then|do|else|sudo|nohup|exec|time|command|caffeinate|xargs)\s+|(?:env|timeout)\s+(?:-\S+\s+)*\S+\s+|-\S+\s+|[A-Za-z_]\w*=\S*\s+)*', '', stueck)
        for muster, handgriff in verbote:
            if handgriff not in treffer and re.match(muster, stueck, re.I):
                treffer.append(handgriff)
    return treffer


# ---------------------------------------------------------------- Windows
AUSGEFUEHRT = re.compile(r'(?:\b(?:bash|sh|zsh|pwsh|powershell|cmd)(?:\.exe)?["\']?(?:\s+[^\s;&|"\']+)*?\s+(?:-l?c|-Command|//?c)|\beval)\s*$', re.I)
BAU = re.compile(r'\bdotnet(?:\.exe)?["\']?\s+(build|publish|msbuild)\b', re.I)
BEENDEN = re.compile(r'Stop-Process|taskkill|CloseMainWindow|\.Kill\(', re.I)
STARTEN = re.compile(r'Start-Process|Invoke-Item', re.I)
CD = re.compile(r'(?:^|[;&|({\s])(?:(popd|Pop-Location)\b|(?:cd|pushd|Set-Location|Push-Location|sl)\s+(?:-(?:Literal)?Path\s+)?'
                r'(?:"([^"]*)"|\'([^\']*)\'|([^\s;&|)]+)))', re.I)
NAME = r'OpenLauncher(?:\.exe|\.lnk)?'
# Der Launcher als Prozess oder EXE. Nicht gemeint: Pfade in den Quellordner, OpenLauncher.csproj, die Commit-Vorsilbe "OpenLauncher: …",
# OpenLauncherMac/Server und CLI-Sitzungen, deren Befehlszeile openlauncher-claude-settings enthält.
LAUNCHER = re.compile(
    r'["\'][*%]?' + NAME + r'[*%]?["\']'                                           # 'OpenLauncher' als ganzer Text
    r'|(?<![\w.-])OpenLauncher\.(?:exe|lnk)(?![\w.])'                              # …\OpenLauncher.exe
    r'|(?<![\w.-])OpenLauncher[\\/]+bin\b'                                         # Ausgabeordner
    r'|\b(?:Get-Process|gps|Stop-Process|spps|taskkill|Start-Process|Invoke-Item)\b[^;|&\n]*?(?<![\w.\\/-])' + NAME + r'(?![\w\\/.-])'
    r'|-[ci]?(?:eq|like|match|in|contains)\s+["\'(@][^"\'\n]*OpenLauncher(?![\w-])'  # Where-Object … -like '*OpenLauncher*'
    r'|\bStart-Process\b[^;|&\n]*OpenLauncher\.(?:csproj|slnx?)\b', re.I)
WERT_OPTION = re.compile(r'^(?:-c|--configuration|-f|--framework|-r|--runtime|-v|--verbosity|-a|--arch|--os|-s|--source|'
                         r'--version-suffix|--artifacts-path|--property|-o|--output)$', re.I)
WEGWERF = re.compile(r'temp|tmp|scratchpad', re.I)


def leer(text, a, b):
    """text[a:b] längengleich leeren, Zeilenumbrüche bleiben: Die Stellen passen weiter zum Original."""
    return text[:a] + re.sub(r'[^\n]', '_', text[a:b]) + text[b:]


def ohne_daten(cmd, ps):
    """Inhalte leeren, die niemand ausführt: Heredocs an cat, python, node …, PowerShell-Here-Strings und Commit-Nachrichten."""
    if ps:
        for m in re.finditer(r'@(["\'])[ \t]*\r?\n(.*?)\r?\n\1@', cmd, re.S):
            cmd = leer(cmd, m.start(2), m.end(2))
    else:
        for a, b in heredoc_daten(cmd, lambda z: not SHELL_ZEILE.search(z)):
            cmd = leer(cmd, a, b)
    for m in re.finditer(r'\s(?:-m|--message)[\s=]+("(?:[^"\\]|\\.)*"|\'[^\']*\')', cmd):
        cmd = leer(cmd, m.start(1) + 1, m.end(1) - 1)
    return cmd


def ohne_text(cmd, ps):
    """Text in Anführungszeichen leeren, damit dort kein Handgriff gefunden wird; ausgeführter Text (bash -c "…", -Command "…") bleibt."""
    def ersatz(m):
        s = m.group(0)
        if AUSGEFUEHRT.search(cmd[max(0, m.start() - 300):m.start()]):
            return s
        return s[0] + re.sub(r'[^\n]', '_', s[1:-1]) + s[-1]
    return re.sub(r'"[^"]*"|\'[^\']*\'' if ps else r'"(?:[^"\\]|\\.)*"|\'[^\']*\'', ersatz, cmd)


def variablen(cmd, ps):
    """Zuweisungen im selben Befehl: D="…/Temp/x" (Bash) bzw. $D = '…' (PowerShell, Groß-/Kleinschreibung egal)."""
    muster = r'\$((?:env:)?\w+)\s*=\s*(?:"([^"]*)"|\'([^\']*)\'|([^\s;|)]+))' if ps else \
        r'(?:^|[;&|\n(]\s*|\bexport\s+|\blocal\s+)([A-Za-z_]\w*)=(?:"([^"]*)"|\'([^\']*)\'|([^\s;&|)]*))'
    return {m.group(1).lower() if ps else m.group(1): m.group(2) or m.group(3) or m.group(4) or '' for m in re.finditer(muster, cmd)}


def aufloesen(wert, var, ps):
    """Variablen aus demselben Befehl oder der Umgebung einsetzen; None, wenn etwas offen bleibt ($(…), unbekannter Name)."""
    for _ in range(6):
        m = re.search(r'\$\{?((?:env:)?[A-Za-z_]\w*)\}?', wert, re.I)
        if not m:
            break
        name = m.group(1)
        ersatz = var.get(name.lower() if ps else name)
        if ersatz is None and name.upper() == 'HOME':
            ersatz = os.path.expanduser('~')
        if ersatz is None:
            ersatz = os.environ.get(re.sub(r'(?i)^env:', '', name))
        if ersatz is None:
            return None
        wert = wert[:m.start()] + ersatz + wert[m.end():]
    if '$' in wert or '`' in wert:
        return None
    wert = re.sub(r'^/([A-Za-z])(?=/|$)', lambda m: m.group(1) + ':', wert)  # Git Bash: /c/Users/… -> c:/Users/…
    return os.path.expanduser(wert)


def ordner_vor(cmd, stelle, cwd, var, ps):
    """Arbeitsordner an dieser Stelle: cwd der Sitzung, danach jedes cd davor im selben Befehl; None = nicht bestimmbar."""
    for m in CD.finditer(cmd, 0, stelle):
        ziel = m.group(2) or m.group(3) or m.group(4)
        ziel = None if m.group(1) or not ziel or ziel == '-' else aufloesen(ziel, var, ps)
        if ziel is None:
            cwd = None
        elif os.path.isabs(ziel):
            cwd = ziel
        elif cwd is not None:
            cwd = os.path.join(cwd, ziel)
    return cwd


def ist_launcher(pfad):
    """Projekt im Launcher-Ordner; eine Kopie im Scratchpad oder TEMP (Worktree neben parallelen Sitzungen) berührt die EXE nicht."""
    teile = os.path.normpath(pfad).replace('\\', '/').lower().split('/')
    if {'temp', 'tmp', 'scratchpad'} & set(teile):
        return False
    return 'openlauncher' in teile or teile[-1] in ('openlauncher.csproj', 'openlauncher.sln', 'openlauncher.slnx')


def bau_trifft_launcher(cmd, sicht, m, cwd, var, ps):
    """Baut dieses dotnet-Teilstück den Launcher in seinen echten Ausgabeordner?"""
    ende = re.compile(r'[;&|\n]').search(sicht, m.end())
    stueck = cmd[m.end():ende.start() if ende else len(cmd)]
    projekt = ausgabe = None
    werte = iter(re.findall(r'(?:"[^"]*"|\'[^\']*\'|[^\s"\'])+', stueck))
    for t in werte:
        if re.match(r'^\d*>', t):                       # Umleitung: > datei bzw. 2>datei
            if re.match(r'^\d*>>?$', t):
                next(werte, None)
            continue
        t = re.sub(r'\\?["\']', '', t)
        if '(' not in t:
            t = t.rstrip(')')                           # Ende einer Gruppe: (cd X && dotnet build)
        if t.startswith('-') or re.match(r'^/[A-Za-z]+(?::|$)', t):
            o = re.match(r'^(?:-o|--output)[=:](.+)$', t, re.I)
            if o:
                ausgabe = o.group(1)
            elif WERT_OPTION.match(t):
                wert = re.sub(r'["\']', '', next(werte, ''))
                if t.lower() in ('-o', '--output'):
                    ausgabe = wert
        elif projekt is None and t:
            projekt = t
    # Prüfbau (Profilregel 9/22): dotnet build nach TEMP, tmp oder in den Scratchpad berührt die Launcher-EXE nicht und täuscht
    # update-launcher.ps1 keinen aktuellen Build vor.
    if m.group(1).lower() == 'build' and ausgabe is not None:
        ziel = aufloesen(ausgabe, var, ps)
        if WEGWERF.search(ziel if ziel is not None else ausgabe):
            return False
    ordner = ordner_vor(cmd, m.start(), cwd, var, ps)
    pfad = ordner if not projekt else None if projekt.startswith('(') else aufloesen(projekt, var, ps)
    if pfad is not None and not os.path.isabs(pfad):
        pfad = os.path.join(ordner, pfad) if ordner is not None else (pfad if ist_launcher(pfad) else None)
    if pfad is None:  # Ziel nicht bestimmbar: wie früher blocken, sobald der Befehl den Launcher-Ordner überhaupt nennt
        return bool(re.search(r'(?<![\w.])OpenLauncher(?![\w-]|[\\/]+Profiles\b)', cmd, re.I))
    return ist_launcher(pfad)


def windows_treffer(cmd, ps, cwd):
    cmd = re.sub(r'`\r?\n' if ps else r'\\\r?\n', lambda m: ' ' * len(m.group(0)), cmd)  # Zeilenfortsetzung
    cmd = ohne_daten(cmd, ps)
    sicht = ohne_text(cmd, ps)
    var = variablen(cmd, ps)
    treffer = []
    if any(bau_trifft_launcher(cmd, sicht, m, cwd, var, ps) for m in BAU.finditer(sicht)):
        treffer.append('Bauen')
    gemeint = LAUNCHER.search(re.sub(r'[\\`]"', '"', cmd))
    if gemeint and BEENDEN.search(sicht):
        treffer.append('Beenden')
    if gemeint and STARTEN.search(sicht):
        treffer.append('Starten')
    return treffer


def pruefe(d, mac):
    """Handgriffe, die geblockt werden (leere Liste = frei)."""
    command = (d.get('tool_input') or {}).get('command') or ''
    if not command.strip() or SKRIPT_AUFRUF.search(command) or re.search(r'guard-aus', command, re.I):
        return []
    if mac:
        return mac_treffer(command) if re.search(r'OpenLauncher', command, re.I) else []
    return windows_treffer(command, d.get('tool_name') == 'PowerShell', d.get('cwd') or None)


def main():
    if sys.platform.startswith('linux'):
        return  # Hostinger-Server: Dort läuft kein OpenLauncher; dotnet build ist dort die erlaubte WPF-Fehlerprüfung.
    try:
        mac = sys.platform == 'darwin'
        treffer = pruefe(json.load(sys.stdin), mac)
    except Exception:
        return
    if not treffer:
        return
    weg = ('bash /Users/frank/proggs/OpenLauncherMac/update-launcher.sh' if mac
           else 'pwsh C:\\Users\\barwa\\proggs\\OpenLauncher\\update-launcher.ps1')
    grund = f"""Blockiert: {' + '.join(treffer)} des OpenLaunchers von Hand.

Nimm stattdessen den vorgeschriebenen Weg:
    {weg}

Warum: Vor diesem Skript wurde mehrfach die ALTE EXE gestartet und als neue Version gemeldet.
Das Skript prüft den Build-Exit-Code, prüft, dass eine neue Datei entstand, und erkennt einen
sofortigen Absturz der neuen Version. Es fragt Frank per Dialog und schließt den Launcher
sauber, statt ihn abzuschießen. Siehe OpenLauncher/SETUP.md, Schritt 5 und 6.

Kompilieren ohne Installation ist frei: dotnet build ... -o <Ordner in TEMP oder im Scratchpad>.
Nach dem Deploy die laufende Version auslesen und die Nummer nennen (Get-Process ist erlaubt)."""
    print(json.dumps({"hookSpecificOutput": {"hookEventName": "PreToolUse", "permissionDecision": "deny",
                                             "permissionDecisionReason": grund}}, ensure_ascii=False))


if __name__ == '__main__':
    main()
