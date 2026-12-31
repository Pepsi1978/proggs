#!/usr/bin/env python3
"""openlauncher-deploy-guard: PreToolUse-Wächter (Bash, PowerShell), erzwingt den vorgeschriebenen Deploy-Weg für den OpenLauncher.

Hintergrund: Vor Einführung von update-launcher.ps1 wurde mehrfach die ALTE EXE gestartet und als neue Version gemeldet: Frank sah
seine Verbesserungen nicht, der Agent behauptete "das ist die neue". Das Skript prüft den Build-Exit-Code, prüft, dass eine neue
Datei entstand, und erkennt einen sofortigen Absturz. Von Hand (Stop-Process + dotnet build + Start-Process) fehlen genau diese
Prüfungen. Der Wächter blockt deshalb Bauen, Beenden und Starten des Launchers von Hand. Nur-Lese-Befehle (Get-Process, Get-Item,
Test-Path) bleiben frei, damit die Versionsprüfung nach dem Deploy möglich ist.

Eine Logik für Windows und Mac (bis 22.12.2026 doppelt in .ps1 und .sh, die jetzt nur noch hierher weiterreichen). Grundregel
unter Windows: Handgriff im Befehl und der OpenLauncher kommt darin vor = blocken. Frei ist nur, was im Text eindeutig harmlos
ist: Prüfbau nach TEMP, wörtlich genanntes anderes Projekt, anderer Prozess oder anderes Programm, Text, den niemand ausführt.
Alle 5 Sperren vom 12. bis 22.12.2026 waren Fehlalarme dieser Art (M30). Variablen gelten als
unklar, außer als Ausgabeordner (Zuweisung zeigt nach TEMP) oder als bloßer Ordner vor einem wörtlichen Programmnamen.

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
MARKE = re.compile(r'<<(-?)\s*(?:"([^"\n]+)"|\'([^\'\n]+)\'|\\?([\w.-]+))')
SHELL_ZEILE = re.compile(r'(?:^|[\s|;&(])(?:bash|sh|zsh|pwsh|powershell)(?:\.exe)?(?:\s|$)', re.I)


def heredocs(c):
    """(zeile, start, stop, ende) jedes echten Heredocs: "<<" in Anführungszeichen und Kommentaren zählt nicht, ohne Endmarke auch nicht."""
    erg, i, q = [], 0, None
    while i < len(c):
        z = c[i]
        if q:
            if z == '\\' and q == '"':
                i += 1
            elif z == q:
                q = None
        elif z in '"\'':
            q = z
        elif z == '\\':
            i += 1
        elif z == '#' and (i == 0 or c[i - 1] in ' \t\n;&|('):
            i = c.find('\n', i)
            if i < 0:
                break
        elif c.startswith('<<', i):
            m = None if c.startswith('<<<', i) else MARKE.match(c, i)
            zeilenende = c.find('\n', m.end()) if m else -1
            if zeilenende >= 0:
                name = m.group(2) or m.group(3) or m.group(4)
                ende = re.compile(r'^' + (r'\t*' if m.group(1) else '') + re.escape(name) + r'[ \t]*\r?$', re.M).search(c, zeilenende + 1)
                if ende:
                    erg.append((c[c.rfind('\n', 0, i) + 1:zeilenende], zeilenende + 1, ende.start(), ende.end()))
                    i = ende.end()
                    continue
            i += 2
        i += 1
    return erg


def heredoc_daten(c, daten):
    """Spannen (start, stop) der Heredocs, die niemand ausführt: daten(zeile) wahr und die geschriebene Datei startet danach keine Shell."""
    spannen = []
    for zeile, start, stop, ende in heredocs(c):
        if not daten(zeile):
            continue
        m = re.search(r'(?:>>?|\btee\b(?:\s+-a)?)\s*("[^"]+"|\'[^\']+\'|[^\s;&|<]+)', zeile)
        name = re.split(r'[\\/]', m.group(1).strip('"\''))[-1] if m else ''
        if name and re.search(r'(?:\b(?:bash|sh|zsh|pwsh|powershell|source|cmd)\b|(?:^|[\n;&|(])\s*(?:\.|&)\s|\./)[^\n;&|]*' + re.escape(name), c[ende:], re.I):
            continue
        spannen.append((start, stop))
    return spannen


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
# Der Launcher kommt vor. Nicht gemeint: Zustandsordner .openlauncher, Profile, OpenLauncherServer/Mac und CLI-Sitzungen, deren
# Befehlszeile openlauncher-claude-settings bzw. -code enthält.
ERWAEHNT = re.compile(r'(?<![\w.])OpenLauncher(?!\w|-claude|[\\/]+Profiles\b)', re.I)
AUSGEFUEHRT = re.compile(r'(?:\b(?:bash|sh|zsh|pwsh|powershell|cmd)(?:\.exe)?["\']?(?:\s+(?:"[^"]*"|\'[^\']*\'|[^\s;&|"\']+))*?\s+(?:-l?c|-Command|//?c)'
                         r'|\b(?:eval|iex|Invoke-Expression))\s*$', re.I)
BAU = re.compile(r'\bdotnet(?:\.exe)?["\']?\s+(build|publish|msbuild|run)(?![\w-])', re.I)
BEENDEN = re.compile(r'Stop-Process|\bspps\b|taskkill|CloseMainWindow|\.Kill\(|\|\s*kill\b', re.I)
STARTEN = re.compile(r'Start-Process|\bsaps\b|Invoke-Item|(?:^|[;&|({\n])\s*["\']?[^\s"\'|;&]*OpenLauncher\.exe\b', re.I)
CD = re.compile(r'(?<![\w$./\\-])(?:cd|pushd|Set-Location|Push-Location|sl)\s+(?:-(?:Literal)?Path\s+|--\s+)?', re.I)
WORT = r'(?:"[^"]*"|\'[^\']*\'|[^\s;&|,"\']+)'
NAMEN = WORT + r'(?:\s*,\s*' + WORT + r')*'
UNKLAR = re.compile(r'[$({`*]')
WEGWERF = re.compile(r'(?:^|[\\/$:%{"\'\s])(?:temp|tmp|scratchpad)(?=[\\/%}"\'\s]|$)', re.I)  # als Ordner oder Variable, nicht in "template"
INTERPRETER = {'dotnet', 'msbuild', 'cmd', 'pwsh', 'powershell', 'bash', 'sh', 'wsl', 'wt', 'windowsterminal', 'start', 'conhost'}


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
    for m in re.finditer(r'\bcommit\b[^\n;|]*?\s(?:-\w*m|--message)[\s=]+("(?:[^"\\]|\\.)*"|\'[^\']*\')', cmd):
        cmd = leer(cmd, m.start(1) + 1, m.end(1) - 1)
    return cmd


def ohne_text(cmd, ps):
    """Text in Anführungszeichen leeren, damit dort kein Handgriff zählt. Sichtbar bleiben ausgeführter Text (bash -c "…", -Command "…",
    iex '…') und ein Programmpfad in Anführungszeichen ("…\\dotnet.exe" build, & "…\\OpenLauncher.exe")."""
    def ersatz(m):
        s, davor = m.group(0), cmd[max(0, m.start() - 400):m.start()]
        if AUSGEFUEHRT.search(davor):
            return s
        if re.search(r'(?:dotnet|OpenLauncher|taskkill)(?:\.exe)?$', s[1:-1], re.I) and re.search(r'&\s*$' if ps else r'(?:^|[;&|({\n])\s*$', davor):
            return s
        return s[0] + re.sub(r'[^\n]', '_', s[1:-1]) + s[-1]
    return re.sub(r'"[^"]*"|\'[^\']*\'' if ps else r'"(?:[^"\\]|\\.)*"|\'[^\']*\'', ersatz, cmd)


def stueck_ende(sicht, ab):
    m = re.compile(r'[;&|\n)}]').search(sicht, ab)
    return m.start() if m else len(sicht)


def ausgeschrieben(text, davor, ps):
    """Variablen durch den Text ihrer letzten Zuweisung davor ersetzen; dient nur der Frage, ob ein Ausgabeordner in TEMP liegt."""
    def wert(m):
        n = re.escape(m.group(1))
        alle = re.findall(r'\$' + n + r'\s*=\s*([^\n;]+)' if ps else r'(?:^|[\s;&|(])' + n + r'=("[^"]*"|\'[^\']*\'|[^\s;&|]*)', davor, re.I if ps else 0)
        return alle[-1] if alle else m.group(0)
    for _ in range(4):
        text = re.sub(r'\$\{?(\w+)\}?(?!\w*:)', wert, text)
    return text


def bau_harmlos(cmd, sicht, m, ps):
    stueck, davor = cmd[m.end():stueck_ende(sicht, m.end())], sicht[:m.start()]
    # Prüfbau (Profilregel 9/22): dotnet build nach TEMP, tmp oder in den Scratchpad berührt die Launcher-EXE nicht und täuscht
    # update-launcher.ps1 keinen aktuellen Build vor.
    aus = re.search(r'\s(?:-o|--output)[\s=:]+(' + WORT + ')', stueck)
    if aus and m.group(1).lower() == 'build' and WEGWERF.search(ausgeschrieben(aus.group(1), cmd[:m.start()], ps)):
        return True
    stueck = re.sub(r'\d*>>?\s*' + WORT, ' ', stueck)  # Umleitungen
    if UNKLAR.search(stueck) or re.search(r'\bxargs\b[^;&|\n]*$', davor):
        return False
    projekt = re.search(r'[^\s"\']*\.(?:\w*proj|slnx?)\b', stueck, re.I)
    if projekt or ERWAEHNT.search(stueck):
        ziel = projekt.group(0) if projekt else stueck
        return not ERWAEHNT.search(stueck) or bool(WEGWERF.search(ziel))
    # Kein Projekt genannt: Dann zählt das letzte cd davor (ohne geschlossene Klammergruppen), wenn es wörtlich woandershin führt.
    for _ in range(5):
        davor = re.sub(r'\([^()]*\)', lambda k: ' ' * len(k.group(0)), davor)
    letztes = list(CD.finditer(davor))
    if not letztes or re.search(r'\b(?:popd|Pop-Location)\b', davor):
        return False
    ziel = re.match(r'(?:"[^"]*"|\'[^\']*\'|[^\s;&|()"\'])*', cmd[letztes[-1].end():]).group(0)
    ziel = re.sub(r'(?i)\$\{?(?:HOME|env:USERPROFILE)\}?', '~', re.sub(r'["\']', '', ziel))
    return not UNKLAR.search(ziel) and not ERWAEHNT.search(ziel) and bool(re.search(r'(?:^|[\\/])\w[\w .-]*[\\/]?$', ziel))


def beenden_harmlos(cmd, sicht, m, ps):
    """Nur wörtlich genannte andere Prozesse; PID, Variable, Platzhalter und Filter bleiben unklar."""
    stueck, verb = cmd[m.end():stueck_ende(sicht, m.end())], m.group(0).lower()
    if verb == 'taskkill':
        namen = [] if re.search(r'//?(?:PID|FI)\b', stueck, re.I) else re.findall(r'//?IM\s+(' + WORT + ')', stueck, re.I)
    elif verb in ('stop-process', 'spps'):
        n = re.search(r'-(?:Process)?Name\s+(' + NAMEN + ')', stueck, re.I)
        if not n:  # Get-Process X | Stop-Process
            anfang = max(sicht.rfind(z, 0, m.start()) for z in ';\n&{}()') + 1
            n = re.fullmatch(r'\s*(?:Get-Process|gps)\s+(?:-Name\s+)?(' + NAMEN + r')(?:\s+-(?:ErrorAction|EA)\s+\w+)?\s*\|\s*', cmd[anfang:m.start()], re.I)
        namen = re.findall(WORT, n.group(1)) if n else []
    else:
        namen = []
    namen = [re.sub(r'["\']', '', n) for n in namen]
    return bool(namen) and all(re.fullmatch(r'[\w .-]+', n) and not re.match(r'OpenLauncher(?:\.exe)?$', n, re.I) for n in namen)


def starten_harmlos(cmd, sicht, m, ps):
    stueck = cmd[m.start():stueck_ende(sicht, m.end())]
    # --jarvis-auftrag startet nur eine CLI-Sitzung neben dem offenen Launcher (OpenLauncher/Services/JarvisAuftrag.cs).
    if '--jarvis-auftrag' in stueck or re.search(r'update-launcher\.(?:ps1|sh)', stueck, re.I):
        return True
    p = re.search(r'-FilePath\s+(' + WORT + ')', stueck, re.I) or re.match(r'[\w-]+\s+(' + WORT + ')', stueck)
    programm = re.sub(r'["\']', '', p.group(1)) if p else ''
    # Variable nur als Ordner vor einem wörtlichen Programmnamen ("$z\\WindowsTerminal.exe"): Der Name entscheidet, was startet.
    # Enthält der Rest des Aufrufs noch eine Variable, könnte sie den Launcher nennen: Dann bleibt der Aufruf unklar.
    if p and '$' not in stueck[p.end():]:
        programm = re.sub(r'^\$(?:env:)?\w+[\\/](?=[\w .-]+\.exe$)', '', programm, flags=re.I)
    if not re.match(r'Start-Process|saps|Invoke-Item', stueck, re.I) or not programm or programm[0] == '-' or UNKLAR.search(programm) \
            or re.search(r'OpenLauncher(?:\.exe|\.lnk)?$|OpenLauncher[\\/]+bin\b', programm, re.I) and not re.match(r'\w+:.*OpenLauncher$', programm):
        return False
    return re.sub(r'\.exe$', '', re.split(r'[\\/]', programm)[-1].lower()) not in INTERPRETER \
        or not ERWAEHNT.search(stueck[:p.start(1)] + stueck[p.end(1):])  # der Ordner des Programms selbst zählt nicht


def im_launcherordner(cwd, sicht, m):
    """dotnet build ohne Projekt und ohne cd davor, während die Sitzung schon im Launcher-Ordner steht."""
    davor = sicht[:m.start()]
    for _ in range(5):
        davor = re.sub(r'\([^()]*\)', ' ', davor)
    return bool(re.search(r'[\\/]OpenLauncher[\\/]?$', cwd or '', re.I)) and not CD.search(davor)


def windows_treffer(cmd, ps, cwd):
    cmd = re.sub(r'`\r?\n' if ps else r'\\\r?\n', lambda m: ' ' * len(m.group(0)), cmd)  # Zeilenfortsetzung
    cmd = ohne_daten(cmd, ps)
    sicht, erwaehnt, treffer = ohne_text(cmd, ps), bool(ERWAEHNT.search(cmd)), []
    for handgriff, muster, harmlos in (('Bauen', BAU, bau_harmlos), ('Beenden', BEENDEN, beenden_harmlos), ('Starten', STARTEN, starten_harmlos)):
        if any((erwaehnt or handgriff == 'Bauen' and im_launcherordner(cwd, sicht, m)) and not harmlos(cmd, sicht, m, ps) for m in muster.finditer(sicht)):
            treffer.append(handgriff)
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
