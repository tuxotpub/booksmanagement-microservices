#!/usr/bin/env python3
"""The GitOps step of the pipelines: writes the images just pushed (images.registry, images.tag) into an Argo CD
environment's values file (k8s/argocd/envs/<env>.yaml) and pushes that commit to the branch Argo CD follows; Argo
CD then rolls the cluster out. Never moves an environment back: if it already runs a commit that this one doesn't
contain (a newer pipeline was faster), it does nothing. Retries when the push is rejected (the branch moved).
Needs git (history of the branch, not shallow), yq v4 (mikefarah) and Python 3.
  ci/gitops-deploy.py k8s/argocd/envs/github.yaml ghcr.io/owner/repo 0123456789ab master [remote]
The commit message carries [skip ci], so the commit starts no pipeline.
"""
import os
import subprocess
import sys
import time
from pathlib import Path

MAX_ATTEMPTS = 5


def git(*args: str, check: bool = True) -> subprocess.CompletedProcess:
    return subprocess.run(["git", *args], check=check)


def succeeds(*args: str) -> bool:
    return subprocess.run(args, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).returncode == 0


def main() -> None:
    if len(sys.argv) not in (5, 6):
        sys.exit(f"usage: {sys.argv[0]} <values file> <registry> <tag (a commit id)> <branch> [remote]")
    file, registry, tag, branch = sys.argv[1:5]
    remote = sys.argv[5] if len(sys.argv) == 6 else "origin"
    env = {**os.environ, "REGISTRY": registry, "TAG": tag}

    top = subprocess.run(["git", "rev-parse", "--show-toplevel"], check=True, capture_output=True, text=True)
    os.chdir(top.stdout.strip())
    if not succeeds("git", "config", "user.name"):
        git("config", "user.name", "CI GitOps")
    if not succeeds("git", "config", "user.email"):
        git("config", "user.email", "ci-gitops@users.noreply.localhost")

    for attempt in range(1, MAX_ATTEMPTS + 1):
        git("fetch", "-q", remote, branch)
        git("checkout", "-q", "-B", f"gitops-{branch}", "FETCH_HEAD")
        current = subprocess.run(["yq", '.images.tag // ""', file], check=True, capture_output=True,
                                 text=True).stdout.strip()
        if (current and succeeds("git", "cat-file", "-e", f"{current}^{{commit}}")
                and not succeeds("git", "merge-base", "--is-ancestor", current, tag)):
            print(f"{file} already runs {current}, which {tag} doesn't contain: not deploying")
            return
        subprocess.run(["yq", "-i", ".images.registry = strenv(REGISTRY) | .images.tag = strenv(TAG)", file],
                       check=True, env=env)
        if git("diff", "--quiet", "--", file, check=False).returncode == 0:
            print(f"{file} already runs {tag}")
            return
        git("commit", "-q", "-m", f"deploy: {tag} to {Path(file).stem} [skip ci]", "--", file)
        if git("push", "-q", remote, f"HEAD:refs/heads/{branch}", check=False).returncode == 0:
            print(f"{file} now runs {registry}/*:{tag}")
            return
        if attempt == MAX_ATTEMPTS:
            sys.exit(f"push rejected {attempt} times")
        print("push rejected (the branch moved), retrying", flush=True)
        time.sleep(attempt)


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as e:
        sys.exit(e.returncode)
