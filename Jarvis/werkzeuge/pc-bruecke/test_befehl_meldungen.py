"""Tests für die Meldungen aus Befehlen (jarvis_hook.befehl_meldungen): nur echte Läufe melden, mit App, Gerät und Grund.
Aufruf: python3 -m pytest Jarvis/werkzeuge/pc-bruecke/test_befehl_meldungen.py  (oder direkt mit python3)."""
import os
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import jarvis_hook as h  # noqa: E402

SKRIPT_TEXT = 'ende() { echo "JARVIS_INSTALL_STATUS=$1${2:+ ($2)}"; }\n  JARVIS_INSTALL_STATUS=installiert*) GUT=1 ;;\n# INSTALL_FAILED_UPDATE_INCOMPATIBLE'


def melde(befehl, stdout="", fehler=False, **mehr):
    aus = {"stdout": stdout, "stderr": ""}
    aus.update(mehr)
    return h.befehl_meldungen(befehl, aus, {"hook_event_name": "PostToolUseFailure" if fehler else "PostToolUse"}, {})


def test_lesen_und_bearbeiten_meldet_nichts():
    assert melde("cd ~/proggs; cat Werkzeuge/jarvis-install/jarvis-install.sh", SKRIPT_TEXT) == []
    assert melde("grep -n jarvis-install Werkzeuge/adb-wlan/auf-beide.sh", SKRIPT_TEXT) == []
    assert melde("python3 - <<'EOF'\nimport os\nos.system('Werkzeuge/jarvis-install/jarvis-install.sh x.apk')\n./gradlew assembleDebug\nEOF", "") == []
    assert melde("bash -n Werkzeuge/jarvis-install/jarvis-install.sh", "") == []
    assert melde("cat x | grep 'git push'", "") == []


def test_einzelinstallation_mit_name_version_weg():
    aus = "App: Kimi Kompass 1.0.12 (de.frank.kimikompass), Update\nSuccess\nJARVIS_INSTALL_STATUS=installiert (192.168.0.197:5555)\n"
    m = melde("cd ~/proggs; Werkzeuge/jarvis-install/jarvis-install.sh KimiKompass/app/build/outputs/apk/debug/app-debug.apk", aus)
    assert m == ["📲 Auf dem Handy installiert (WLAN): Kimi Kompass 1.0.12 (Update)"]


def test_fehler_nennt_app_geraet_und_grund():
    aus = "App: Jarvis 1.8.980 (de.frank.jarvis), Update\nJARVIS_INSTALL_STATUS=fehler (Overlay hat sich nicht gemeldet, nicht installiert)\n"
    m = melde("Werkzeuge/jarvis-install/jarvis-install.sh Jarvis/app/build/outputs/apk/debug/app-debug.apk --ziel tablet", aus, fehler=True)
    assert m == ["🔴 Installation auf dem Tablet fehlgeschlagen: Jarvis 1.8.980 (Update) auf dem Tablet: Overlay hat sich nicht gemeldet, nicht installiert"]


def test_sammelinstallation_teilerfolg():
    aus = ("Lade Nova Drehen vorab aufs Gerät über 10.8.0.7:5555 ...\nErgebnis: Nova Drehen 1.0.6 installiert\n"
           "Ergebnis: kaputt.apk nicht installiert (Paket der APK nicht lesbar)\nJARVIS_INSTALL_ERGEBNIS 1 installiert\n"
           "JARVIS_INSTALL_STATUS=fehler (1 von 2 installiert, nicht: kaputt.apk)\n")
    m = melde("Werkzeuge/jarvis-install/jarvis-install.sh a/app/build/x.apk b.apk", aus, fehler=True)
    assert m[0] == "📲 Auf dem Handy installiert (Tunnel): Nova Drehen 1.0.6"
    assert m[1].startswith("🔴 Installation fehlgeschlagen auf dem Handy: kaputt.apk (Paket der APK nicht lesbar)")


def test_auf_beide_je_geraet():
    aus = ("handy (192.168.0.197:5555): KimiKompass → installiert\ntablet (192.168.0.190:5555): KimiKompass → fehler (Gerät (tablet) nicht erreichbar)\n"
           "AUF_BEIDE_STATUS=teilweise (1 nicht installiert)\n")
    m = melde("~/proggs/Werkzeuge/adb-wlan/auf-beide.sh KimiKompass/app/build/outputs/apk/debug/app-debug.apk", aus, fehler=True)
    assert m == ["📲 Auf dem Handy installiert (WLAN): KimiKompass", "🔴 Installation auf dem Tablet fehlgeschlagen auf dem Tablet: KimiKompass (Gerät (tablet) nicht erreichbar)"]


def test_hintergrund_erst_laeuft_dann_ergebnis():
    with tempfile.NamedTemporaryFile("w", suffix=".log", delete=False) as f:
        datei = f.name
    z = {}
    befehl = f"cd ~/proggs; Werkzeuge/jarvis-install/jarvis-install.sh NovaDrehen/app/build/outputs/apk/debug/app-debug.apk > {datei} 2>&1"
    m = h.befehl_meldungen(befehl, {"stdout": "", "backgroundTaskId": "b1"}, {"hook_event_name": "PostToolUse"}, z)
    assert m == ["⏳ Installation läuft im Hintergrund: NovaDrehen → Handy"]
    assert h.hintergrund_ergebnisse(z) == []   # noch kein Ergebnis
    with open(datei, "w") as f:
        f.write("App: Nova Drehen 1.0.6 (de.frank.novadrehen), Update\nJARVIS_INSTALL_STATUS=installiert (10.8.0.7:5555)\n")
    assert h.hintergrund_ergebnisse(z) == ["📲 Auf dem Handy installiert (Tunnel): Nova Drehen 1.0.6 (Update)"]
    assert h.hintergrund_ergebnisse(z) == []   # genau einmal
    os.unlink(datei)


def test_bau_git_apk_update():
    assert melde("cd Jarvis && ./gradlew assembleDebug -q", "") == ["🔨 Bau erfolgreich (assembleDebug)"]
    assert melde("./gradlew assembleDebug", "BUILD FAILED in 3s", fehler=True) == ["🔴 Bau fehlgeschlagen (assembleDebug)"]
    assert melde("git add a && git commit -q -m x && git pull -q --rebase && git push -q", "") == ["📦 Committet", "⬆️ Gepusht"]
    assert melde("git push", "! [rejected] main -> main (fetch first)", fehler=True) == ["🔴 Push fehlgeschlagen"]
    assert melde("pwsh -NoProfile -File ~/x/apk-update/scripts/apk-update.ps1 -Projekt Jarvis", "APK_UPDATE_STATUS=ausgesetzt\n") == ["⏸️ APK-Update ausgesetzt, kein Upload (Jarvis)"]
    assert melde("cat ~/x/apk-update/SKILL.md", "APK_UPDATE_STATUS=fehler") == []


def test_anfuehrungszeichen_und_wrapper():
    # Befunde des Reviews vom 01.12.2026
    assert melde('grep -n "git commit\\|git push" x.sh', "") == []
    assert melde('grep -E "foo|git push" .', "") == []
    assert melde('grep -rn "x\\|auf-beide.sh" .', "", fehler=True) == []
    assert melde("bash gradlew assembleDebug", "") == ["🔨 Bau erfolgreich (assembleDebug)"]
    assert melde("timeout 600 ./gradlew assembleDebug", "") == ["🔨 Bau erfolgreich (assembleDebug)"]
    assert melde("./gradlew testDebugUnitTest --build-cache", "") == []
    assert melde("git push --dry-run", "") == []
    aus = "handy (10.8.0.7:5555): X → installiert\nAUF_BEIDE_STATUS=fertig\n"
    assert melde('& "C:\\Program Files\\Git\\bin\\bash.exe" ~/proggs/Werkzeuge/adb-wlan/auf-beide.sh X/app/build/x.apk', aus) == ["📲 Auf dem Handy installiert (Tunnel): X"]
    aus = "App: Nova Drehen 1.0.6 (de.frank.novadrehen), Update\nAPK_INSTALL_STATUS=installiert (10.8.0.7:5555)\n"
    assert melde("ssh -i ~/k root@10.8.0.1 'su - jarvis -c \"cd ~/proggs && Werkzeuge/apk-delta/apk-install.sh /tmp/n.apk\" 2>&1'", aus) == ["📲 Auf dem Handy installiert (Tunnel): Nova Drehen 1.0.6 (Update)"]
    assert melde("jarvis-install.sh \\\n x.apk \\\n --ziel tablet", "JARVIS_INSTALL_STATUS=installiert (10.8.0.8:5555)\n")[0].startswith("📲 Auf dem Tablet installiert (Tunnel)")


def test_schritte_einzeln_bewertet():
    aus = "APK_UPDATE_STATUS=vorbereitet\n"
    m = melde("pwsh -File ~/x/apk-update.ps1 -Projekt X; git add -A && git commit -m v && git push", aus)
    assert m == ["📝 APK-Update vorbereitet (X): Versionslog ergänzt, noch nichts hochgeladen", "📦 Committet", "⬆️ Gepusht"]
    assert melde("git commit -m x && git push", "nothing to commit, working tree clean", fehler=True)[0] == "🔴 Commit fehlgeschlagen"
    assert melde("./gradlew assembleDebug 2>&1 | grep -E '^e:'", "", fehler=True) == ["🔨 Bau erfolgreich (assembleDebug)"]
    assert melde("adb -s 10.8.0.8:5555 install -r X/app/build/a.apk", "Success\n") == ["📲 Auf dem Tablet installiert (Tunnel): X"]


def test_vordergrund_mit_umleitung_liest_datei():
    with tempfile.NamedTemporaryFile("w", suffix=".log", delete=False) as f:
        f.write("App: A 1.0 (de.a), Update\nJARVIS_INSTALL_STATUS=installiert (192.168.0.197:5555)\n")
        datei = f.name
    assert melde(f"Werkzeuge/jarvis-install/jarvis-install.sh A/app/build/a.apk > {datei} 2>&1", "") == ["📲 Auf dem Handy installiert (WLAN): A 1.0 (Update)"]
    os.unlink(datei)


if __name__ == "__main__":
    for name, f in list(globals().items()):
        if name.startswith("test_"):
            f()
            print("ok", name)
