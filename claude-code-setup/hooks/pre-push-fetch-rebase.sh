#!/bin/sh
# Pre-push hook: automatic fetch + rebase BEFORE push
# Prevents push rejections when other CLIs (Codex, Gemini, macOS) pushed in the meantime.
# Single source: claude-code-setup/hooks/pre-push-fetch-rebase.sh, copied to .git/hooks/pre-push by
# setup-windows.ps1 and setup-macos.sh — reinstall after every clone.
#
# Rebases only when the push carries HEAD itself. Tools that push a detached commit (ledgers written with
# commit-tree, e.g. the Flaschenhals-Konsolidierer) never touch the work tree; a rebase there is useless and
# blocked every such push while unrelated files were unmerged. Never rebases over unresolved conflicts and
# only pops a stash it created itself (a failed stash used to pop someone else's older stash).

REMOTE="$1"
EINGABE=$(cat)

# Position (1-based) of the stash this hook created, found by its SHA: a parallel session's autostash may
# have been pushed on top of it in the meantime.
eigener_stash_platz() {
    git stash list --format=%H 2>/dev/null | grep -n -x "$STASH_EIGEN" | head -n 1 | cut -d: -f1
}

# Applies the hook's own stash by SHA and drops exactly that entry. Never resets anything: if git refuses
# (a parallel session edited the same file meanwhile) the stash stays and the caller reports it.
eigenen_stash_zurueck() {
    [ -n "$(eigener_stash_platz)" ] || return 1
    if ! git stash apply --quiet --index "$STASH_EIGEN" 2>/dev/null; then
        # --index refuses without touching anything when the staged parts cannot be restored: once more without it.
        [ -z "$(git ls-files -u 2>/dev/null)" ] || return 1
        git stash apply --quiet "$STASH_EIGEN" 2>/dev/null || return 1
    fi
    PLATZ=$(eigener_stash_platz)
    [ -n "$PLATZ" ] && git stash drop --quiet "stash@{$((PLATZ - 1))}" 2>/dev/null
    return 0
}

stash_hinweis() {
    echo "[pre-push] ACHTUNG: Die nicht committeten Änderungen liegen noch im Stash $STASH_EIGEN (stash@{$(( $(eigener_stash_platz) - 1 ))})."
    [ -n "$(git ls-files -u 2>/dev/null)" ] && echo "[pre-push] Ungelöste Konflikte: $(git diff --name-only --diff-filter=U | tr '\n' ' ')— selbst auflösen, sonst blockieren sie jeden Pull und die UpdateZentrale."
    echo "[pre-push] Zurückholen: git stash apply --index $STASH_EIGEN, danach den Eintrag mit git stash drop entfernen."
}
HEAD_SHA=$(git rev-parse HEAD 2>/dev/null) || HEAD_SHA="-"

# Empty stdin: git already knows the push is non-fast-forward (origin/main fetched earlier) and leaves the ref
# out — that is the classic "behind" case of a normal push, so it counts as a HEAD push.
case "$EINGABE" in
    "") PUSHT_HEAD=1 ;;
    *" $HEAD_SHA "*) PUSHT_HEAD=1 ;;
    *) PUSHT_HEAD=0 ;;
esac

if [ "$PUSHT_HEAD" = 1 ] && { [ "$REMOTE" = "origin" ] || [ -z "$REMOTE" ]; }; then
    if [ -n "$(git ls-files -u 2>/dev/null)" ]; then
        echo "[pre-push] Ungelöste Konflikte im Arbeitsbaum — kein automatisches Rebase."
    elif git fetch origin 2>/dev/null; then
        REMOTE_MAIN=$(git rev-parse origin/main 2>/dev/null) || true
        BASE=$(git merge-base HEAD origin/main 2>/dev/null) || true
        if [ -n "$REMOTE_MAIN" ] && [ -n "$BASE" ] && [ "$BASE" != "$REMOTE_MAIN" ]; then
            echo "[pre-push] Behind origin/main — rebasing..."
            ALT=$(git rev-parse HEAD)
            DIRTY=0
            if ! git diff --quiet 2>/dev/null || ! git diff --cached --quiet 2>/dev/null; then
                STASH_VORHER=$(git rev-parse -q --verify refs/stash 2>/dev/null) || STASH_VORHER=""
                git stash --quiet 2>/dev/null
                STASH_EIGEN=$(git rev-parse -q --verify refs/stash 2>/dev/null) || STASH_EIGEN=""
                if [ -n "$STASH_EIGEN" ] && [ "$STASH_EIGEN" != "$STASH_VORHER" ]; then
                    DIRTY=1
                else
                    echo "[pre-push] ERROR: Stash fehlgeschlagen — Push abgebrochen."
                    exit 1
                fi
            fi
            if git rebase origin/main --quiet 2>/dev/null; then
                if [ "$DIRTY" -eq 1 ]; then
                    # A conflicted pop used to stay behind silently (20.12.2026): its unmerged files blocked
                    # every later pull and the UpdateZentrale for days. Predict the apply without touching
                    # anything (0 clean, 1 conflict, else git cannot tell, e.g. git < 2.40 on the Mac).
                    git merge-tree --write-tree --merge-base="$ALT" HEAD "$STASH_EIGEN" >/dev/null 2>&1
                    VORHERSAGE=$?
                    if [ "$VORHERSAGE" -ne 0 ]; then
                        # Take the rebase back with --keep: it refuses instead of overwriting a file someone
                        # edited meanwhile; then the changes go back onto their own base, where they apply cleanly.
                        if git reset --quiet --keep "$ALT" 2>/dev/null && eigenen_stash_zurueck; then
                            echo "[pre-push] ERROR: Nicht committete Änderungen kollidieren mit origin/main$([ "$VORHERSAGE" -ne 1 ] && echo ' (git kann es nicht vorhersagen)') — Rebase zurückgenommen, Arbeitsbaum wie vorher, Push abgebrochen."
                            echo "[pre-push] Erst diese Änderungen committen oder selbst abgleichen, dann erneut pushen."
                        else
                            echo "[pre-push] ERROR: Nicht committete Änderungen kollidieren mit origin/main, der Arbeitsbaum ließ sich nicht wiederherstellen — Push abgebrochen."
                            stash_hinweis
                        fi
                        exit 1
                    fi
                    if ! eigenen_stash_zurueck; then
                        echo "[pre-push] ERROR: Rebase erfolgreich, aber die nicht committeten Änderungen ließen sich nicht zurücklegen — Push abgebrochen."
                        stash_hinweis
                        exit 1
                    fi
                fi
                # Git fixed the pushed SHAs before this hook ran: the old commits would be rejected anyway.
                echo "[pre-push] Rebase erfolgreich — dieser Push trägt noch den alten Stand. Bitte jetzt erneut pushen."
                exit 1
            else
                echo "[pre-push] ERROR: Rebase conflict! Push aborted."
                echo "[pre-push] Fix manually: git rebase --abort && git fetch origin && git rebase origin/main"
                git rebase --abort 2>/dev/null
                if [ "$DIRTY" -eq 1 ] && ! eigenen_stash_zurueck; then stash_hinweis; fi
                exit 1
            fi
        fi
    fi
fi

# Git LFS pre-push check (reads the same ref lines from stdin)
command -v git-lfs >/dev/null 2>&1 || { printf >&2 "\n%s\n\n" "This repository is configured for Git LFS but 'git-lfs' was not found on your path."; exit 2; }
if [ -n "$EINGABE" ]; then printf '%s\n' "$EINGABE"; fi | git lfs pre-push "$@"
