#!/usr/bin/env python3
"""Renders the arc42 document and every diagram of the documentation. Needs only Docker (tools pinned in containers).
  ./render.py          -> build/arc42.html + build/images/, and refreshes the pictures of the Markdown files (../images)
  ./render.py pdf      -> also build/arc42.pdf
  ./render.py check    -> like the first, but fails if ../images is not up to date instead of refreshing it (CI)

Sources in diagrams/: *.puml = UML (PlantUML), c4/workspace.dsl = C4 model (Structurizr), architecture/arch_*.py =
architecture and deployment (Diagrams). Markdown can't render them, so the pictures it shows are committed.
"""
import os
import re
import shutil
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
BUILD = HERE / "build"
IMAGES = BUILD / "images"
PUBLISHED = HERE.parent / "images"
MARKDOWN = ("readme.md", "docs/technical-reference.md", "k8s/README.md")
STRUCTURIZR = "structurizr/structurizr:2026.10.26"
RENDERER = "bm-docs-renderer:local"


def docker(image: str, *args: str, mount: str = "/documents", workdir: str = "/documents") -> None:
    subprocess.run(["docker", "run", "--rm", "-u", f"{os.getuid()}:{os.getgid()}", "-e", "HOME=/tmp",
                    "-e", "PYTHONDONTWRITEBYTECODE=1", "-v", f"{HERE}:{mount}", "-w", workdir, image, *args], check=True)


def export_c4() -> None:
    """The views of the Structurizr model as C4-PlantUML: build/c4/structurizr-<view>.puml."""
    docker(STRUCTURIZR, "export", "-workspace", "diagrams/c4/workspace.dsl", "-format", "plantuml/c4plantuml",
           "-output", "build/c4", mount="/usr/local/structurizr", workdir="/usr/local/structurizr")
    # C4-PlantUML's legend lists every style twice; the exporter has no option to leave it out
    for file in (BUILD / "c4").glob("*.puml"):
        file.write_text(re.sub(r"(?m)^SHOW_LEGEND\(.*\)\n", "", file.read_text(encoding="utf-8")), encoding="utf-8")


def draw_architecture(script: Path) -> None:
    docker(RENDERER, "python3", f"/documents/diagrams/architecture/{script.name}", workdir="/documents/build/images")


def asciidoctor(command: str) -> None:
    # absolute image directories: the PDF converter would look for the pictures next to the source instead
    images = ["-a", "imagesdir=/documents/build/images"] if command == "asciidoctor-pdf" else []
    docker(RENDERER, command, "-r", "asciidoctor-diagram", "--failure-level=WARN",
           "-a", "imagesoutdir=/documents/build/images", *images, "-D", "build", "arc42.adoc")


def markdown_images() -> set[str]:
    names: set[str] = set()
    for file in MARKDOWN:
        names.update(re.findall(r"\]\([^)\s]*images/([\w.-]+)\)", (ROOT / file).read_text(encoding="utf-8")))
    return names


def publish(check: bool) -> None:
    names = markdown_images()
    missing = sorted(name for name in names if not (IMAGES / name).is_file())
    if missing:
        sys.exit(f"Shown in a Markdown file, but not rendered: {', '.join(missing)}")
    present = {file.name for file in PUBLISHED.glob("*")}
    stale = sorted(name for name in names
                   if name not in present or (PUBLISHED / name).read_bytes() != (IMAGES / name).read_bytes())
    unused = sorted(present - names)
    if check:
        if stale or unused:
            sys.exit(f"docs/images is not up to date, run docs/arc42/render.py and commit: {', '.join(stale + unused)}")
        return
    PUBLISHED.mkdir(exist_ok=True)
    for name in stale:
        shutil.copyfile(IMAGES / name, PUBLISHED / name)
        print(f"Updated: docs/images/{name}")
    for name in unused:
        print(f"No longer used by a Markdown file, delete it: docs/images/{name}")


def main() -> None:
    mode = sys.argv[1] if len(sys.argv) > 1 else ""
    if mode not in ("", "pdf", "check"):
        sys.exit(__doc__)
    IMAGES.mkdir(parents=True, exist_ok=True)
    # the Dockerfile alone is the build context: nothing is copied into the image
    subprocess.run(["docker", "build", "-q", "-t", RENDERER, "-"], input=(HERE / "Dockerfile").read_bytes(), check=True)
    with ThreadPoolExecutor(max_workers=4) as pool:
        jobs = [pool.submit(export_c4)]
        jobs += [pool.submit(draw_architecture, file) for file in sorted((HERE / "diagrams/architecture").glob("arch_*.py"))]
        for job in jobs:
            job.result()
    asciidoctor("asciidoctor")
    if mode == "pdf":
        asciidoctor("asciidoctor-pdf")
    publish(check=mode == "check")
    print(f"Rendered: {BUILD / 'arc42.html'}")


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as e:
        sys.exit(e.returncode)
