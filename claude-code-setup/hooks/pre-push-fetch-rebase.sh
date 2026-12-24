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

# Pops the stash this hook created, only while it is still the top entry. Fails (stash kept, nothing
# left unmerged) when applying it does not go through cleanly: a conflicted pop is undone at once.
eigenen_stash_zurueck() {
    [ "$(git rev-parse -q --verify refs/stash 2>/dev/null)" = "$STASH_EIGEN" ] || return 1
    git stash pop --quiet --index 2>/dev/null && return 0
    if [ -z "$(git ls-files -u 2>/dev/null)" ] && [ "$(git rev-parse -q --verify refs/stash 2>/dev/null)" = "$STASH_EIGEN" ]; then
        # --index refused (staged parts cannot be restored here) without touching anything: once more without it.
        git stash pop --quiet 2>/dev/null && return 0
    fi
    # Conflict markers or a half apply: back to the rebased HEAD, the stash still holds every change.
    [ -n "$(git ls-files -u 2>/dev/null)" ] && git reset --quiet --hard HEAD
    return 1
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
                if [ "$DIRTY" -eq 1 ] && ! eigenen_stash_zurueck; then
                    # The local changes collide with the new commits. A conflicted pop used to stay behind
                    # silently (20.12.2026): its unmerged files blocked every later pull and the UpdateZentrale
                    # for days. Take the rebase back instead and give the changes back on their own base.
                    git reset --quiet --hard "$ALT"
                    eigenen_stash_zurueck >/dev/null 2>&1
                    echo "[pre-push] ERROR: Nicht committete Änderungen kollidieren mit origin/main — Rebase zurückgenommen, Arbeitsbaum wie vorher, Push abgebrochen."
                    echo "[pre-push] Erst diese Änderungen committen oder selbst abgleichen, dann erneut pushen."
                    exit 1
                fi
                # Git fixed the pushed SHAs before this hook ran: the old commits would be rejected anyway.
                echo "[pre-push] Rebase erfolgreich — dieser Push trägt noch den alten Stand. Bitte jetzt erneut pushen."
                exit 1
            else
                echo "[pre-push] ERROR: Rebase conflict! Push aborted."
                echo "[pre-push] Fix manually: git rebase --abort && git fetch origin && git rebase origin/main"
                git rebase --abort 2>/dev/null
                [ "$DIRTY" -eq 1 ] && eigenen_stash_zurueck
                exit 1
            fi
        fi
    fi
fi

# Git LFS pre-push check (reads the same ref lines from stdin)
command -v git-lfs >/dev/null 2>&1 || { printf >&2 "\n%s\n\n" "This repository is configured for Git LFS but 'git-lfs' was not found on your path."; exit 2; }
if [ -n "$EINGABE" ]; then printf '%s\n' "$EINGABE"; fi | git lfs pre-push "$@"
