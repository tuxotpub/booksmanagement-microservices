#!/usr/bin/env python3
"""Renders the arc42 document to HTML (and optionally PDF) with Asciidoctor + asciidoctor-diagram (PlantUML).
Uses a local asciidoctor if it has asciidoctor-diagram, otherwise the official Docker image.
  ./render.py          -> build/arc42.html (+ build/images/*.svg)
  ./render.py pdf      -> also build/arc42.pdf
"""
import os
import shutil
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
OUT = "build"


def local_asciidoctor() -> bool:
    return shutil.which("asciidoctor") is not None and subprocess.run(
        ["gem", "list", "-i", "asciidoctor-diagram"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL
    ).returncode == 0


def run(*args: str, local: bool) -> None:
    if not local:
        args = ("docker", "run", "--rm", "-u", f"{os.getuid()}:{os.getgid()}", "-e", "HOME=/tmp",
                "-v", f"{HERE}:/documents", "-w", "/documents", "asciidoctor/docker-asciidoctor", *args)
    subprocess.run(args, cwd=HERE, check=True)


def main() -> None:
    (HERE / OUT).mkdir(parents=True, exist_ok=True)
    local = local_asciidoctor()
    run("asciidoctor", "-r", "asciidoctor-diagram", "-D", OUT, "arc42.adoc", local=local)
    if sys.argv[1:2] == ["pdf"]:
        run("asciidoctor-pdf", "-r", "asciidoctor-diagram", "-D", OUT, "arc42.adoc", local=local)
    print(f"Rendered: {HERE / OUT / 'arc42.html'}")


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as e:
        sys.exit(e.returncode)
