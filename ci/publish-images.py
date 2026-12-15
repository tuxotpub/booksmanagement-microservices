#!/usr/bin/env python3
"""Builds the images of docker-compose.yaml and docker-compose.mfe.yaml (the same build definitions as a local
`docker compose build`), tags the ones built from this repository (bm/<name>:1.0) as <registry>/<name>:<tag> and
pushes them. Used by .github/workflows/ci.yml and .gitlab-ci.yml; needs docker with the compose plugin, Python 3 and a
`docker login` to the registry.
  ci/publish-images.py ghcr.io/owner/repo 0123456789ab
"""
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
COMPOSE_FILES = (["docker", "compose"], ["docker", "compose", "-f", "docker-compose.mfe.yaml"])


def run(*args: str) -> None:
    subprocess.run(args, cwd=ROOT, check=True)


def main() -> None:
    if len(sys.argv) != 3:
        sys.exit(f"usage: {sys.argv[0]} <registry> <tag>")
    registry, tag = sys.argv[1], sys.argv[2]

    for compose in COMPOSE_FILES:
        run(*compose, "build")

    images = set()
    for compose in COMPOSE_FILES:
        out = subprocess.run([*compose, "config", "--images"], cwd=ROOT, check=True, capture_output=True, text=True)
        images.update(line for line in out.stdout.split() if line.startswith("bm/"))
    for image in sorted(images):
        name = image.removeprefix("bm/").split(":", 1)[0]
        run("docker", "tag", image, f"{registry}/{name}:{tag}")
        run("docker", "push", "-q", f"{registry}/{name}:{tag}")


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as e:
        sys.exit(e.returncode)
