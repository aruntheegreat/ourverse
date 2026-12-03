#!/usr/bin/env python3
"""Checks that account deletion covers every couple sub-collection in use.

Deleting an account erases the couple document and everything below it. A
collection that is written by the Android app or the web client but missing
from the deletion lists in AuthRepository.kt would survive the deletion, and
the security rules keep it private to a couple that no longer exists — so it
could never be read or removed again.

The check is static: it collects every literal `.collection("name")` in the
Kotlin sources and every `collection(db, "couples", …, "name")` /
`doc(db, "couples", …, "name")` in the web client, and reports names that
neither appear in COUPLE_COLLECTIONS nor are a declared nested collection.
Collections reached through a variable (the call's ICE candidates) cannot be
seen this way; they are declared in NESTED_COLLECTIONS and covered by hand.

    python3 scripts/check_couple_collections.py
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
AUTH_REPOSITORY = ROOT / "app/src/main/java/com/lovenote/app/auth/AuthRepository.kt"
KOTLIN_SOURCES = ROOT / "app/src/main/java"
WEB_CLIENT = ROOT / "hosting/app/index.html"

# Collections that live at the top level, not below a couple document.
TOP_LEVEL = {"users", "couples", "invites"}

KOTLIN_COLLECTION = re.compile(r'\.collection\(\s*"([A-Za-z0-9_-]+)"\s*\)')
WEB_COLLECTION = re.compile(
    r'(?:collection|doc)\(\s*db\s*,\s*"couples"\s*,\s*[^,()]+,\s*"([A-Za-z0-9_-]+)"'
)
LIST_OF = re.compile(r"val\s+(\w+)\s*(?::[^=]+)?=\s*listOf\((.*?)\)", re.S)
MAP_OF = re.compile(r"val\s+(\w+)\s*(?::[^=]+)?=\s*mapOf\((.*?)\n\s*\)", re.S)
PAIR = re.compile(r'"([A-Za-z0-9_-]+)"\s+to\s+listOf\(([^)]*)\)')
STRING = re.compile(r'"([A-Za-z0-9_-]+)"')


def declared_lists() -> tuple[list[str], dict[str, list[str]]]:
    source = AUTH_REPOSITORY.read_text(encoding="utf-8")
    lists = {name: STRING.findall(body) for name, body in LIST_OF.findall(source)}
    nested: dict[str, list[str]] = {}
    for name, body in MAP_OF.findall(source):
        if name != "NESTED_COLLECTIONS":
            continue
        for parent, children in PAIR.findall(body):
            nested[parent] = STRING.findall(children)
    if "COUPLE_COLLECTIONS" not in lists or not nested:
        sys.exit(
            f"{AUTH_REPOSITORY.relative_to(ROOT)}: could not find COUPLE_COLLECTIONS "
            "and NESTED_COLLECTIONS"
        )
    return lists["COUPLE_COLLECTIONS"], nested


def used_collections() -> list[tuple[str, int, str]]:
    found: list[tuple[str, int, str]] = []
    for path in sorted(KOTLIN_SOURCES.rglob("*.kt")):
        if path == AUTH_REPOSITORY:
            continue  # the deletion code itself names what it deletes
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            for name in KOTLIN_COLLECTION.findall(line):
                found.append((str(path.relative_to(ROOT)), number, name))
    if WEB_CLIENT.exists():
        for number, line in enumerate(WEB_CLIENT.read_text(encoding="utf-8").splitlines(), 1):
            for name in WEB_COLLECTION.findall(line):
                found.append((str(WEB_CLIENT.relative_to(ROOT)), number, name))
    return found


def main() -> int:
    couple_collections, nested = declared_lists()
    problems: list[str] = []

    if len(set(couple_collections)) != len(couple_collections):
        problems.append("COUPLE_COLLECTIONS contains duplicates")
    for parent in nested:
        if parent not in couple_collections:
            problems.append(
                f'NESTED_COLLECTIONS names "{parent}", which is not in COUPLE_COLLECTIONS'
            )

    covered = set(couple_collections) | {child for children in nested.values() for child in children}
    for location, number, name in used_collections():
        if name in TOP_LEVEL or name in covered:
            continue
        problems.append(
            f'{location}:{number}: collection "{name}" is not erased by account deletion'
        )

    if problems:
        print("Couple collections that account deletion would leave behind:\n")
        for problem in problems:
            print("  " + problem)
        print(
            "\nAdd the collection to COUPLE_COLLECTIONS (or NESTED_COLLECTIONS) in "
            f"{AUTH_REPOSITORY.relative_to(ROOT)}."
        )
        return 1

    print(
        f"OK: all couple collections used by the app and the web client "
        f"({len(covered)} names) are erased by account deletion."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
