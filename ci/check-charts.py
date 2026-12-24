#!/usr/bin/env python3
"""Lints the Helm charts and renders them with every values file they are deployed with (kind defaults, the Argo CD
environments). Needs helm and Python 3. Used by both CI pipelines."""
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CHART = "k8s/helm/booksmanagement"
BOOTSTRAP = "k8s/argocd/bootstrap"


def run(*args: str, quiet: bool = False) -> None:
    subprocess.run(args, cwd=ROOT, check=True, stdout=subprocess.DEVNULL if quiet else None)


def main() -> None:
    run("helm", "lint", CHART)
    run("helm", "template", "t", CHART, "-n", "booksmanagement", quiet=True)
    print("render with TLS", flush=True)
    run("helm", "template", "t", CHART, "-n", "booksmanagement", "-f", "k8s/kind/tls-values.yaml", quiet=True)
    run("helm", "template", "root", BOOTSTRAP, "-n", "argocd", "--set", "tls.enabled=true", quiet=True)
    print("render with the mesh", flush=True)
    run("helm", "template", "t", CHART, "-n", "booksmanagement", "--set", "mesh.enabled=true", quiet=True)
    run("helm", "template", "root", BOOTSTRAP, "-n", "argocd", "--set", "mesh.enabled=true", quiet=True)
    for env in sorted((ROOT / "k8s/argocd/envs").glob("*.yaml")):
        rel = env.relative_to(ROOT).as_posix()
        print(f"render with {rel}", flush=True)
        run("helm", "template", "t", CHART, "-n", "booksmanagement", "-f", rel, quiet=True)
        run("helm", "template", "root", BOOTSTRAP, "-n", "argocd", "--set", f"env={env.stem}", quiet=True)
    run("helm", "lint", BOOTSTRAP)


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as e:
        raise SystemExit(e.returncode)
