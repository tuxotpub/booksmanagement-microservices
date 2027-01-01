#!/usr/bin/env python3
"""Lints the Helm charts and renders them with every values file they are deployed with (kind defaults, the Argo CD
environments). Also checks that the committed rendering, which k8s/kubectl/up.py deploys, is up to date.
Needs helm and Python 3. Used by both CI pipelines."""
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CHART = "k8s/helm/booksmanagement"
BOOTSTRAP = "k8s/argocd/bootstrap"
RENDERED = "k8s/helm/booksmanagement.yaml"


def run(*args: str, quiet: bool = False) -> None:
    subprocess.run(args, cwd=ROOT, check=True, stdout=subprocess.DEVNULL if quiet else None)


def check_rendered() -> None:
    """Compares without the file's header and without blank lines (they differ between Helm versions)."""
    print(f"check {RENDERED}", flush=True)
    current = subprocess.run(["helm", "template", "booksmanagement", CHART, "-n", "booksmanagement",
                              "--set", "kafkaUi.enabled=true"], cwd=ROOT, check=True, text=True,
                             stdout=subprocess.PIPE).stdout
    committed = (ROOT / RENDERED).read_text()
    expected, actual = ([line for line in text[text.index("---\n"):].splitlines() if line.strip()]
                        for text in (current, committed))
    if expected != actual:
        raise SystemExit(f"{RENDERED} is out of date: regenerate it with the command in its header")


def main() -> None:
    run("helm", "lint", CHART)
    run("helm", "template", "t", CHART, "-n", "booksmanagement", quiet=True)
    print("render with TLS", flush=True)
    run("helm", "template", "t", CHART, "-n", "booksmanagement", "-f", "k8s/kind/tls-values.yaml", quiet=True)
    run("helm", "template", "root", BOOTSTRAP, "-n", "argocd", "--set", "tls.enabled=true", quiet=True)
    print("render with the mesh", flush=True)
    run("helm", "template", "t", CHART, "-n", "booksmanagement", "--set", "mesh.enabled=true", quiet=True)
    run("helm", "template", "root", BOOTSTRAP, "-n", "argocd", "--set", "mesh.enabled=true", quiet=True)
    print("render without Redis", flush=True)
    run("helm", "template", "t", CHART, "-n", "booksmanagement", "--set", "redis.enabled=false", quiet=True)
    print("render with the read replica", flush=True)
    run("helm", "template", "t", CHART, "-n", "booksmanagement", "--set", "postgres.replica.enabled=true", quiet=True)
    print("render without autoscaling", flush=True)
    run("helm", "template", "t", CHART, "-n", "booksmanagement", "--set", "services.autoscaling.enabled=false", quiet=True)
    for env in sorted((ROOT / "k8s/argocd/envs").glob("*.yaml")):
        rel = env.relative_to(ROOT).as_posix()
        print(f"render with {rel}", flush=True)
        run("helm", "template", "t", CHART, "-n", "booksmanagement", "-f", rel, quiet=True)
        run("helm", "template", "root", BOOTSTRAP, "-n", "argocd", "--set", f"env={env.stem}", quiet=True)
    run("helm", "lint", BOOTSTRAP)
    check_rendered()


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as e:
        raise SystemExit(e.returncode)
