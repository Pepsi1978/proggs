# Jarvis-Brücke startet Sitzungen mit abgelaufener Claude-Anmeldung: `loggedIn` bleibt true (17.12.2026)

**Stand:** 17.12.2026 · Claude Code 2.1.351, macOS · betrifft `Jarvis/werkzeuge/pc-bruecke/jarvis_pc_bruecke.py`; dieselbe Prüfung
(nur `loggedIn`) steht in `jarvis-pc-bruecke.ps1`.

## Symptom
- Ein Programmierauftrag vom Handy wird als gestartet gemeldet, die Sitzung steht aber sofort bei
  „Login reached its time limit · Please run /login“ (`authentication_failed`). Am 17.12.2026 um 12:42:10, gelöst erst mit `/login` um 12:49:15.
- Beim nächsten Auftrag (12:46:59) meldet die Brücke „abgemeldet“, ohne dass sich jemand abgemeldet hätte.

## Ursache
- Eine Claude-Anmeldung gilt höchstens rund 28 Tage (19.11.2026 09:02 → 17.12.2026), auch wenn sie täglich benutzt wird. Das Ende steht
  in `claude auth status --json` als `loginExpiresAt` (gleicher Wert wie `refreshTokenExpiresAt` im Schlüsselbund). Beim neuen Login
  liegt es 27 Tage 17 Stunden nach `/login`; der Ablauf des alten (17.12., etwa 02:03 Uhr) ist daraus hochgerechnet, nicht beobachtet.
- `loggedIn` blieb nach diesem Ende true, bis eine Sitzung den toten Login bemerkte. Beleg: Die frische Prüfung vor dem Start um
  12:42:06 ließ den Auftrag durch, eine Sekunde später fand `claude-login-sync.py` (prüft `refreshTokenExpiresAt`) keinen brauchbaren Login.

## Behebung
- `anmeldestand()` wertet zusätzlich `loginExpiresAt` aus: acht Stunden danach (so lange gilt ein Zugriffstoken höchstens noch) zählt die
  Anmeldung als „abgemeldet“. Der Auftrag wird dann mit Anleitung abgelehnt statt in eine tote Sitzung gestartet, und `pc_status` zeigt es vorher.
  Fehlt das Feld, gilt wie bisher nur `loggedIn`. Regression: `test_anmeldung.py`.
- Bewusste Lücke: In den acht Stunden nach `loginExpiresAt` startet die Brücke weiter, obwohl die Sitzung schon tot sein kann (ob das
  Zugriffstoken noch gilt, zeigt `auth status` nicht). Das meldet dann wie bisher der Hook.
- Offen: `jarvis-pc-bruecke.ps1` (Windows) braucht dieselbe Prüfung.

## Vorbeugung
- Wer den Anmeldestand von Claude Code prüft, liest `loggedIn` **und** `loginExpiresAt`.
- `/login` vor dem Ablauf erneuert die Frist. Nächster Ablauf am Mac: 14.01.2027, 05:49 Uhr.
