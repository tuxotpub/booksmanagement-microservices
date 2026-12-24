#!/usr/bin/env python3
"""Runs the Playwright E2E tests. They build and start the compose stack themselves (spring-boot-docker-compose). Then
saves the state and the logs of the containers to e2e-tests/target/compose-logs, whatever the result. Used by
.github/workflows/e2e.yml, .gitlab/e2e.yml and Jenkinsfile.e2e; needs docker with the compose plugin, a JDK 25 and Python 3.
  ci/run-e2e.py                     # leaves the stack running (Jenkinsfile.e2e removes it itself)
  ci/run-e2e.py --install-browser   # first installs Chromium and its system libraries (apt; root or sudo)
"""
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LOGS = ROOT / "e2e-tests/target/compose-logs"
MAVEN = ["./mvnw", "-B", "-ntp", "-Pe2e", "-pl", "e2e-tests"]


def save_logs() -> None:
    LOGS.mkdir(parents=True, exist_ok=True)
    for name, command in {"ps": ["ps", "-a"], "logs": ["logs", "--no-color", "--timestamps"]}.items():
        with open(LOGS / f"{name}.txt", "w", encoding="utf-8") as file:
            subprocess.run(["docker", "compose", *command], cwd=ROOT, stdout=file, stderr=subprocess.STDOUT)


def main() -> None:
    if sys.argv[1:] not in ([], ["--install-browser"]):
        sys.exit(f"usage: {sys.argv[0]} [--install-browser]")
    if sys.argv[1:]:
        subprocess.run([*MAVEN, "test-compile", "exec:java", "-Dexec.mainClass=com.microsoft.playwright.CLI",
                        "-Dexec.args=install --with-deps chromium", "-Dexec.classpathScope=test"], cwd=ROOT, check=True)
    try:
        subprocess.run([*MAVEN, "verify"], cwd=ROOT, check=True)
    finally:
        save_logs()


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as e:
        sys.exit(e.returncode)
