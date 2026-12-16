#!/usr/bin/env python3
"""Bricht ab, wenn private Listeneintraege, Schluessel oder Sicherungen in Git landen wuerden.

Die Vergleichsliste liegt ausserhalb des Repos, einmal je Klon einstellen:
  git config bariero.privat /pfad/zum/ordner
Geprueft werden nur hinzugefuegte Zeilen. Die Ausgabe nennt die Datei, nie den Eintrag.

  pruefe_privat.py commit                    vorgemerkte Aenderungen
  pruefe_privat.py push <alt> <neu> <remote> alle Commits, die der Server noch nicht hat
"""
import os
import re
import subprocess
import sys

DOMAIN = re.compile(rb"[a-z0-9_-]+(?:\.[a-z0-9_-]+)+")
FORBIDDEN = re.compile(
    r"(\.jks|\.keystore|\.p12|\.apk|\.aab|\.(bariero|blockada)\.json)$"
    r"|(^|/)(keystore[^/]*\.properties|gesperrt\.txt|erlaubt\.txt|local\.properties|merged_blocklist|privat/|shared_prefs/)"
)
ZERO = "0" * 40


def git(*args):
    return subprocess.run(("git",) + args, check=True, capture_output=True).stdout


def private_entries():
    setting = subprocess.run(("git", "config", "--type=path", "bariero.privat"), capture_output=True).stdout
    folder = setting.decode().strip()
    if not folder:
        return set()
    entries = set()
    for name in ("gesperrt.txt", "erlaubt.txt"):
        path = os.path.join(folder, name)
        if os.path.exists(path):
            with open(path, "rb") as f:
                entries |= {l.strip().lower() for l in f if l.strip() and not l.startswith(b"#")}
    return entries


def check(patch, entries):
    problems, name = set(), "?"
    for line in patch.split(b"\n"):
        if line.startswith(b"diff --git "):
            name = line.rsplit(b" b/", 1)[-1].decode("utf8", "replace")
            deleted = False
        elif line.startswith(b"deleted file"):
            deleted = True
        elif line.startswith(b"+++ ") or line.startswith(b"Binary files ") or line.startswith(b"new file"):
            if not deleted and FORBIDDEN.search(name):
                problems.add((name, "gehoert nicht ins Repo"))
        elif line.startswith(b"+") and entries:
            if entries.intersection(DOMAIN.findall(line.lower())):
                problems.add((name, "enthaelt einen Eintrag aus deinen privaten Listen"))
    return problems


def main():
    entries = private_entries()
    if not entries:
        print("Hinweis: keine private Vergleichsliste eingestellt (bariero.privat), pruefe nur Dateinamen.", file=sys.stderr)
    if sys.argv[1] == "commit":
        patch = git("diff", "--cached", "--no-color", "--no-ext-diff")
    else:
        old, new, remote = sys.argv[2:5]
        if new == ZERO:
            return 0
        # upstream ist das oeffentliche Original, dessen Commits sind nicht unsere
        patch = git("log", "-p", "-m", "--no-color", "--no-ext-diff", "--format=", new,
                    "--not", "--remotes=" + remote, "--remotes=upstream")
    problems = check(patch, entries)
    for name, why in sorted(problems):
        print(f"GESPERRT: {name} {why}", file=sys.stderr)
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
