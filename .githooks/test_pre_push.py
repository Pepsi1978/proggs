#!/usr/bin/env python3
"""Prüft den Push-Hook in Wegwerf-Repos: Ein Buch-Push der Update-Werkzeuge (eigener Commit, nicht HEAD) fasst den
Arbeitsbaum nie an, ein normaler Push bei zurückliegendem HEAD rebased weiterhin und behält offene Änderungen."""
import os
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
QUELLE = "claude-code-setup/hooks/pre-push-fetch-rebase.sh"


def git(ordner, *a, pruefen=True):
    r = subprocess.run(["git", "-C", str(ordner), *a], capture_output=True, text=True, encoding="utf-8", errors="replace")
    if pruefen and r.returncode:
        raise AssertionError(f"git {' '.join(a)}: {r.stderr or r.stdout}")
    return r.stdout.strip() if pruefen else r


class PushHook(unittest.TestCase):
    def setUp(self):
        self.t = Path(tempfile.mkdtemp(prefix="push-hook-"))
        git(self.t, "init", "-q", "--bare", "-b", "main", "origin.git")
        self.a, self.b = self.t / "a", self.t / "b"
        git(self.t, "clone", "-q", "origin.git", "a")
        for name, mail in (("user.name", "t"), ("user.email", "t@example.invalid"), ("core.autocrlf", "false")):
            git(self.a, "config", name, mail)
        for pfad in (".githooks/pre-push", QUELLE):
            (self.a / pfad).parent.mkdir(parents=True, exist_ok=True)
            shutil.copy(REPO / pfad, self.a / pfad)
        (self.a / "offen.txt").write_text("alt\n", encoding="utf-8")
        git(self.a, "checkout", "-q", "-b", "main", pruefen=False)
        git(self.a, "add", "-A")
        git(self.a, "update-index", "--chmod=+x", ".githooks/pre-push")
        git(self.a, "commit", "-q", "-m", "start")
        git(self.a, "push", "-q", "-u", "origin", "main")
        git(self.a, "config", "core.hooksPath", ".githooks")
        git(self.t, "clone", "-q", "origin.git", "b")
        for name, mail in (("user.name", "t"), ("user.email", "t@example.invalid")):
            git(self.b, "config", name, mail)
        (self.b / "neu.txt").write_text("von einem anderen Rechner\n", encoding="utf-8")
        git(self.b, "add", "-A")
        git(self.b, "commit", "-q", "-m", "anderer Rechner")
        git(self.b, "push", "-q", "origin", "HEAD:main")
        # In a: HEAD liegt zurück, und eine fremde Sitzung hat eine offene Änderung.
        (self.a / "offen.txt").write_text("offene Arbeit\n", encoding="utf-8")
        git(self.a, "fetch", "-q", "origin")

    def tearDown(self):
        shutil.rmtree(self.t, ignore_errors=True)

    def buch_push(self):
        baum = git(self.a, "rev-parse", "origin/main^{tree}")
        commit = git(self.a, "commit-tree", baum, "-p", "origin/main", "-m", "Buch")
        r = git(self.a, "push", "-q", "origin", f"{commit}:refs/heads/main", pruefen=False)
        self.assertEqual(r.returncode, 0, r.stderr + r.stdout)
        return commit

    def test_buch_push_fasst_arbeitsbaum_und_head_nicht_an(self):
        kopf, reflog = git(self.a, "rev-parse", "HEAD"), git(self.a, "reflog", "HEAD")
        commit = self.buch_push()
        git(self.a, "fetch", "-q", "origin")
        self.assertEqual(git(self.a, "rev-parse", "origin/main"), commit)
        self.assertEqual(git(self.a, "rev-parse", "HEAD"), kopf)
        self.assertEqual(git(self.a, "reflog", "HEAD"), reflog)  # kein stash, kein rebase
        self.assertEqual((self.a / "offen.txt").read_text(encoding="utf-8"), "offene Arbeit\n")

    def test_normaler_push_rebased_und_behaelt_offene_arbeit(self):
        (self.a / "eigen.txt").write_text("eigen\n", encoding="utf-8")
        git(self.a, "add", "eigen.txt")
        git(self.a, "commit", "-q", "-m", "eigen")
        erster = git(self.a, "push", "-q", "origin", "HEAD:main", pruefen=False)
        if erster.returncode:  # nach dem Rebase verlangt der Hook einen zweiten Push
            git(self.a, "push", "-q", "origin", "HEAD:main")
        self.assertEqual(git(self.a, "rev-parse", "HEAD"), git(self.t / "origin.git", "rev-parse", "main"))
        self.assertTrue((self.a / "neu.txt").exists())
        self.assertEqual((self.a / "offen.txt").read_text(encoding="utf-8"), "offene Arbeit\n")
        self.assertEqual(git(self.a, "stash", "list"), "")


if __name__ == "__main__":
    unittest.main()
