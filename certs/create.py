#!/usr/bin/env python3
"""Creates the TLS certificates of the local setups: a certificate authority (CA) of your own and one certificate for
localhost, *.localhost hosts of the kind cluster, gitlab and nexus. Used by ci/local/setup.py and k8s/kind/up.py (TLS=1),
which call it themselves, and docker-compose.tls.yaml (run it before the first start). Idempotent: the CA stays, the certificate is renewed 30 days before it expires or when NAMES
changes. Needs openssl (1.1.1 or newer) and Python 3.
  certs/create.py

Everything goes to certs/generated/ (not in git):
  ca.crt               trust this one, in the browser and for git/curl (docs/technical-reference.md, "TLS")
  ca.key               never share it. The CA is limited to the names above, so even a stolen key can't sign others.
  tls.crt, tls.key     the servers' certificate and key. The key is readable for all, because containers read it as other users
                       (Keycloak); the directory itself is closed to everyone but you.
  certs.d/nexus:5000/  the CA where a Docker engine looks for it (mounted into Docker-in-Docker)
"""
import os
import subprocess
import sys
import tempfile
from pathlib import Path

OUT = Path(__file__).resolve().parent / "generated"
CA_DAYS = 3650
DAYS = 397  # the longest that browsers accept from public CAs
RENEW_SECONDS = 30 * 24 * 3600
# *.localhost hosts one by one: browsers don't accept a wildcard directly below a top-level name
NAMES = ["localhost", "author-service.localhost", "publication-service.localhost", "grafana.localhost",
         "kafka-ui.localhost", "argocd.localhost", "gitlab", "nexus"]
SAN = ",".join([*(f"DNS:{name}" for name in NAMES), "IP:127.0.0.1"])

CA_CONFIG = """
[req]
distinguished_name = dn
x509_extensions = ext
prompt = no
[dn]
CN = Books Manager local CA
[ext]
basicConstraints = critical, CA:TRUE, pathlen:0
keyUsage = critical, keyCertSign, cRLSign
subjectKeyIdentifier = hash
nameConstraints = critical, permitted;DNS:localhost, permitted;DNS:gitlab, permitted;DNS:nexus, permitted;IP:127.0.0.1/255.255.255.255
"""
EXTENSIONS = f"""
basicConstraints = critical, CA:FALSE
keyUsage = critical, digitalSignature
extendedKeyUsage = serverAuth
subjectKeyIdentifier = hash
authorityKeyIdentifier = keyid
subjectAltName = {SAN}
"""


def openssl(*args: object, input: str | None = None) -> None:
    subprocess.run(["openssl", *(str(a) for a in args)], input=input, text=True, check=True,
                   stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)


def new_key(path: Path) -> None:
    path.touch(mode=0o600)
    openssl("genpkey", "-algorithm", "EC", "-pkeyopt", "ec_paramgen_curve:P-256", "-out", path)


def is_current(ca: Path, crt: Path, names: Path) -> bool:
    """Signed by this CA, for these names, and not about to expire."""
    if not crt.is_file() or not names.is_file() or names.read_text() != SAN:
        return False
    return all(subprocess.run(["openssl", *args], capture_output=True).returncode == 0 for args in (
        ["x509", "-in", str(crt), "-noout", "-checkend", str(RENEW_SECONDS)], ["verify", "-CAfile", str(ca), str(crt)]))


def main() -> None:
    OUT.mkdir(exist_ok=True)
    OUT.chmod(0o700)
    ca_crt, ca_key = OUT / "ca.crt", OUT / "ca.key"
    crt, key, names = OUT / "tls.crt", OUT / "tls.key", OUT / "names.txt"

    with tempfile.TemporaryDirectory() as tmp:
        config, extensions, request = Path(tmp, "ca.cnf"), Path(tmp, "ext.cnf"), Path(tmp, "tls.csr")
        if not (ca_crt.is_file() and ca_key.is_file()):
            new_key(ca_key)
            config.write_text(CA_CONFIG)
            openssl("req", "-x509", "-new", "-sha256", "-key", ca_key, "-days", CA_DAYS, "-config", config, "-out", ca_crt)
            print(f"created the CA {os.path.relpath(ca_crt)}")
        if not is_current(ca_crt, crt, names):
            new_key(key)
            extensions.write_text(EXTENSIONS)
            openssl("req", "-new", "-key", key, "-subj", "/CN=localhost", "-out", request)
            openssl("x509", "-req", "-sha256", "-in", request, "-CA", ca_crt, "-CAkey", ca_key, "-set_serial",
                    f"0x{os.urandom(16).hex()}", "-days", DAYS, "-extfile", extensions, "-out", crt)
            names.write_text(SAN)
            print(f"created the certificate {os.path.relpath(crt)}")

    key.chmod(0o644)

    docker_ca = OUT / "certs.d/nexus:5000/ca.crt"
    docker_ca.parent.mkdir(parents=True, exist_ok=True)
    docker_ca.write_bytes(ca_crt.read_bytes())


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as e:
        sys.exit(f"openssl: {e.stderr}")
