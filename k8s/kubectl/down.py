#!/usr/bin/env python3
"""Deletes the kind cluster of up.py with everything in it (volumes included), like k8s/kind/down.py. To keep the data and
only stop it:
  docker stop $(kind get nodes --name booksmanagement)   (docker start ... later)
"""
import os
import subprocess
import sys

if __name__ == "__main__":
    cluster = os.environ.get("KIND_CLUSTER") or "booksmanagement"
    sys.exit(subprocess.run(["kind", "delete", "cluster", "--name", cluster]).returncode)
