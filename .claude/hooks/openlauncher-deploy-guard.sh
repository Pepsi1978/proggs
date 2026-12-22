#!/usr/bin/env bash
# openlauncher-deploy-guard: nur noch Huelle, die Logik steht in openlauncher-deploy-guard.py (Windows und Mac gemeinsam).
# .claude/settings.json ruft die .py direkt auf; die Huelle bedient Sitzungen, die noch die alte Hook-Zeile geladen haben.
case "$(uname -s 2>/dev/null)" in Linux) exit 0 ;; Darwin) PY=python3 ;; *) PY=python ;; esac
"$PY" -X utf8 "$(dirname "$0")/openlauncher-deploy-guard.py" 2>/dev/null
exit 0
