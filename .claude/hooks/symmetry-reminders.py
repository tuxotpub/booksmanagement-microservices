#!/usr/bin/env python3
"""PostToolUse (Edit|Write|MultiEdit): remind Claude of the counterpart a change usually needs.

Each reminder is given once per session (state file in the temp dir), so it stays a nudge, not noise.
"""
import json
import os
import re
import sys
import tempfile

RULES = [
    ("service-mirror", r"^(author|publication)-service/src/(main|test)/",
     "author-service (Java) and publication-service (Kotlin) are structural mirrors: check whether this change needs "
     "its counterpart in the other service (skill mirror-change, agent service-parity-checker)."),
    ("dto", r"/adapter/inbound/web/[^/]*(Dto|Api)\.(java|kt)$",
     "The REST API is the UI contract: a DTO/API change also goes into frontend-spa/src/app/features/*/data/, "
     "frontend-spa-react/src/features/*/data/ and frontend-mfe/projects/*/src/app/features/*/data/ (and maybe the E2E selectors)."),
    ("migration", r"/db/migration/V\d+__.*\.sql$",
     "Schema: also change bm_aud.<table>_aud, keep it H2 + PostgreSQL portable, update the entity and its *Row projection."),
    ("wire", r"/adapter/(inbound|outbound)/messaging/[^/]*(Message|EventListener|EventPublisher)\.(java|kt)$",
     "Kafka wire format: keep it backwards compatible (add fields only) and change the other service's reader/writer too."),
    ("frontend", r"^frontend-(spa|spa-react|mfe)/",
     "UI changes usually go into frontend-spa, frontend-spa-react and frontend-mfe; labels/headings are E2E selectors (e2e-tests)."),
    ("compose", r"^(docker-compose[^/]*\.ya?ml|traefik/|keycloak/|debezium/)",
     "Compose-stack change: the Helm chart in k8s/ usually needs the symmetric change (agent deployment-parity-checker)."),
    ("ci", r"^(\.github/workflows/|\.gitlab-ci\.yml|\.gitlab/|Jenkinsfile\.e2e)",
     "Keep .github/workflows/ci.yml and .gitlab-ci.yml in step (nightly: e2e.yml, .gitlab/e2e.yml and Jenkinsfile.e2e); shared logic belongs in ci/*.py."),
]


def main() -> int:
    try:
        data = json.load(sys.stdin)
    except json.JSONDecodeError:
        return 0
    path = (data.get("tool_input") or {}).get("file_path") or ""
    project = os.environ.get("CLAUDE_PROJECT_DIR") or data.get("cwd") or "."
    rel = os.path.relpath(os.path.abspath(path), project) if path else ""
    if not rel or rel.startswith(".."):
        return 0

    state_file = os.path.join(tempfile.gettempdir(), f"bm-claude-reminders-{data.get('session_id', 'x')}.json")
    try:
        with open(state_file) as f:
            seen = set(json.load(f))
    except (OSError, ValueError):
        seen = set()

    notes = []
    for key, pattern, text in RULES:
        if key not in seen and re.search(pattern, rel):
            seen.add(key)
            notes.append(text)
    if not notes:
        return 0

    try:
        with open(state_file, "w") as f:
            json.dump(sorted(seen), f)
    except OSError:
        pass
    print(json.dumps({"hookSpecificOutput": {
        "hookEventName": "PostToolUse",
        "additionalContext": "Reminder: " + " ".join(notes),
    }}))
    return 0


if __name__ == "__main__":
    sys.exit(main())
