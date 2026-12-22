#!/usr/bin/env python3
"""PreToolUse (Edit|Write|MultiEdit): guard the Flyway migrations.

PRODUCTIVE = False (now): the product is not productive yet. Schema changes go into V1__init_schema.sql;
any other migration file is refused.

PRODUCTIVE = True (set it when the product goes live): refuse changes to applied migrations. A migration counts as applied when it is committed (in HEAD) or when a newer migration exists
next to it. Editing one breaks Flyway's checksum validation on every database that ran it.
The newest, uncommitted migration of a service stays editable.
"""
import json
import os
import re
import subprocess
import sys

PRODUCTIVE = False
MIGRATION = re.compile(r"(^|/)src/main/resources/db/migration/V(\d+)__[^/]+\.sql$")


def main() -> int:
    try:
        data = json.load(sys.stdin)
    except json.JSONDecodeError:
        return 0
    path = (data.get("tool_input") or {}).get("file_path") or ""
    match = MIGRATION.search(path)
    if not match:
        return 0
    if not PRODUCTIVE:
        if os.path.basename(path) == "V1__init_schema.sql":
            return 0
        print("Blocked: the product is not productive yet, so no further Flyway migrations. "
              "Change V1__init_schema.sql instead (skill flyway-migration).", file=sys.stderr)
        return 2
    if not os.path.exists(path):
        return 0  # a new migration

    project = os.environ.get("CLAUDE_PROJECT_DIR") or data.get("cwd") or "."
    rel = os.path.relpath(os.path.abspath(path), project)
    committed = subprocess.run(
        ["git", "-C", project, "cat-file", "-e", f"HEAD:{rel}"],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    ).returncode == 0

    version = int(match.group(2))
    folder = os.path.dirname(path)
    newer = [f for f in os.listdir(folder)
             if (m := re.match(r"V(\d+)__", f)) and int(m.group(1)) > version]

    if committed or newer:
        reason = "it is committed" if committed else f"newer migrations exist ({', '.join(sorted(newer))})"
        print(f"Blocked: {rel} is an applied Flyway migration ({reason}). Editing it breaks checksum "
              f"validation on existing databases. Add a new V<next>__<description>.sql instead "
              f"(skill flyway-migration).", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
