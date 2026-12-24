#!/usr/bin/env python3
"""Starts the local GitLab, runner and Nexus (docker-compose.ci.yaml) and configures them for .gitlab-ci.yml. Idempotent:
re-run it after a change (not while a pipeline runs: the runner is registered anew).
  - Nexus: admin password, Docker repository bm-docker (port 5000), user "ci" who may push to it
  - certificates: certs/create.py (a local CA; trust it as docs/technical-reference.md, "TLS", says)
  - GitLab: private project root/booksmanagement, its default branch (deploy job and force pushes allowed), the CI/CD
    variables CI_REGISTRY* (Nexus instead of GitLab's registry), GITOPS_TOKEN and GIT_SSL_CAINFO, an instance runner
Then push a branch as the last lines of the output say: that starts the pipeline.
  ci/local/setup.py                       # stops at Nexus' licence until it is accepted in the UI
  ci/local/setup.py --accept-nexus-eula   # accepts it for you: https://www.sonatype.com/usage/community-edition-eula
Needs docker with the compose plugin, openssl and Python 3.

Environment (the ports: docker-compose.ci.yaml):
  NEXUS_ADMIN_PASSWORD  password setup.py gives Nexus' admin      (default bm-nexus-local)
  NEXUS_CI_PASSWORD     password of the pipeline's Nexus user     (default bm-nexus-ci-local, 8+ characters)
  GITLAB_BRANCH         the local project's default branch        (default main)
"""
import base64
import datetime
import json
import os
import secrets
import ssl
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
HERE = ROOT / "ci/local"
CERTS = ROOT / "certs/generated"
COMPOSE = ["docker", "compose", "-f", str(ROOT / "docker-compose.ci.yaml")]
NEXUS_PASSWORD = os.environ.get("NEXUS_ADMIN_PASSWORD") or "bm-nexus-local"
CI_USER = "ci"
CI_PASSWORD = os.environ.get("NEXUS_CI_PASSWORD") or "bm-nexus-ci-local"
BRANCH = os.environ.get("GITLAB_BRANCH") or "main"
DOCKER_REPO = "bm-docker"
REGISTRY = "nexus:5000"  # as the jobs see it; also in certs/create.py
PROJECT = "booksmanagement"
RUNNER = "bm-local"
TOKEN_NAME = "bm-local-ci"


def step(message: str) -> None:
    print(f"\n==> {message}", flush=True)


def compose(*args: str, input: str | None = None, capture: bool = False) -> str:
    result = subprocess.run([*COMPOSE, *args], cwd=ROOT, input=input, text=True, check=True,
                            stdout=subprocess.PIPE if capture else None)
    return (result.stdout or "").strip()


def urlopen(request: urllib.request.Request | str, timeout: int):
    """Trusts the local CA only."""
    return urllib.request.urlopen(request, timeout=timeout, context=ssl.create_default_context(cafile=CERTS / "ca.crt"))


class Api:
    """A JSON REST API; an unexpected status ends the script."""

    def __init__(self, base: str, headers: dict[str, str]):
        self.base = base
        self.headers = headers

    def call(self, method: str, path: str, body: object = None, ok: tuple[int, ...] = (200, 201, 202, 204)):
        """Returns (status, parsed body). A str body is sent as text/plain, anything else as JSON."""
        headers = dict(self.headers)
        data = None
        if body is not None:
            headers["Content-Type"] = "text/plain" if isinstance(body, str) else "application/json"
            data = (body if isinstance(body, str) else json.dumps(body)).encode()
        request = urllib.request.Request(self.base + path, data=data, headers=headers, method=method)
        try:
            with urlopen(request, timeout=60) as response:
                status, text = response.status, response.read().decode()
        except urllib.error.HTTPError as e:
            status, text = e.code, e.read().decode(errors="replace")
        if status not in ok:
            sys.exit(f"{method} {self.base}{path}: {status} {text[:500]}")
        try:
            return status, json.loads(text) if text else None
        except json.JSONDecodeError:
            return status, text


def nexus_api(url: str, password: str) -> Api:
    credentials = base64.b64encode(f"admin:{password}".encode()).decode()
    return Api(f"{url}/service/rest/v1", {"Authorization": f"Basic {credentials}"})


def wait_for(url: str) -> None:
    """The proxy answers (502) before the application does."""
    deadline = time.monotonic() + 300
    while True:
        try:
            with urlopen(url, timeout=10):
                return
        except OSError:  # includes URLError and HTTPError
            if time.monotonic() > deadline:
                sys.exit(f"{url} doesn't answer")
            time.sleep(3)


def setup_nexus(url: str, accept_eula: bool) -> None:
    step("Nexus")
    wait_for(f"{url}/service/rest/v1/status")
    api = nexus_api(url, NEXUS_PASSWORD)
    status, _ = api.call("GET", "/security/users?userId=admin", ok=(200, 401, 403))
    if status != 200:
        # first run: the generated password (the file is gone once the password was changed)
        try:
            initial = compose("exec", "-T", "nexus", "cat", "/nexus-data/admin.password", capture=True)
        except subprocess.CalledProcessError:
            sys.exit("Nexus' admin password was changed: set NEXUS_ADMIN_PASSWORD")
        nexus_api(url, initial).call("PUT", "/security/users/admin/change-password", NEXUS_PASSWORD)

    status, eula = api.call("GET", "/system/eula", ok=(200, 404))
    if status == 200 and not eula["accepted"]:
        if not accept_eula:
            sys.exit(f"Nexus' Community Edition licence isn't accepted yet. Sign in at {url} (admin /\n"
                     f"{NEXUS_PASSWORD}) and finish the setup wizard, or run this script with --accept-nexus-eula. Then run it again.")
        api.call("POST", "/system/eula", {**eula, "accepted": True})

    repository = {
        "name": DOCKER_REPO, "online": True,
        "storage": {"blobStoreName": "default", "strictContentTypeValidation": True, "writePolicy": "allow"},
        "docker": {"v1Enabled": False, "forceBasicAuth": True, "httpPort": 5000},
    }
    role = {"id": CI_USER, "name": CI_USER, "description": "Pipeline: push and pull images", "roles": [],
            "privileges": [f"nx-repository-view-docker-{DOCKER_REPO}-*"]}
    user = {"userId": CI_USER, "firstName": "GitLab", "lastName": "CI", "emailAddress": "ci@bm.local",
            "password": CI_PASSWORD, "status": "active", "roles": [CI_USER]}

    path = "/repositories/docker/hosted"
    exists = api.call("GET", f"{path}/{DOCKER_REPO}", ok=(200, 404))[0] == 200
    api.call(*(("PUT", f"{path}/{DOCKER_REPO}") if exists else ("POST", path)), repository)
    exists = api.call("GET", f"/security/roles/{CI_USER}", ok=(200, 404))[0] == 200
    api.call(*(("PUT", f"/security/roles/{CI_USER}") if exists else ("POST", "/security/roles")), role)
    users = api.call("GET", f"/security/users?userId={CI_USER}")[1]
    if any(u["userId"] == CI_USER for u in users):  # the filter also matches prefixes
        api.call("PUT", f"/security/users/{CI_USER}/change-password", CI_PASSWORD)
    else:
        api.call("POST", "/security/users", user)


def root_token() -> str:
    """A short-lived API token of root, created in the container (sent over stdin: not in any process list)."""
    token = f"glpat-{secrets.token_hex(10)}"
    compose("exec", "-T", "gitlab", "gitlab-rails", "runner", "-", input=f"""
user = User.find_by_username('root')
user.personal_access_tokens.active.where(name: '{TOKEN_NAME}').each(&:revoke!)
token = user.personal_access_tokens.create(scopes: ['api'], name: '{TOKEN_NAME}', expires_at: 2.days.from_now)
token.set_token('{token}')
token.save!
""")
    return token


def setup_project(api: Api) -> None:
    project = f"/projects/{urllib.parse.quote(f'root/{PROJECT}', safe='')}"
    if api.call("GET", project, ok=(200, 404))[0] == 404:
        api.call("POST", "/projects", {"name": PROJECT, "path": PROJECT, "visibility": "private"})

    # The deploy job commits to this branch as a Developer. Force pushes: your next push doesn't contain that commit.
    branch = urllib.parse.quote(BRANCH, safe="")
    api.call("DELETE", f"{project}/protected_branches/{branch}", ok=(204, 404))
    api.call("POST", f"{project}/protected_branches",
             {"name": BRANCH, "push_access_level": 30, "merge_access_level": 30, "allow_force_push": True})

    for token in api.call("GET", f"{project}/access_tokens?state=active")[1]:
        if token["name"] == "gitops":
            api.call("DELETE", f"{project}/access_tokens/{token['id']}")
    expires = datetime.date.today() + datetime.timedelta(days=360)
    gitops = api.call("POST", f"{project}/access_tokens", {
        "name": "gitops", "scopes": ["write_repository"], "access_level": 30, "expires_at": expires.isoformat()})[1]

    # project variables; GitLab predefines CI_REGISTRY* only with its own registry, which is off
    variables = [{"key": key, "value": value, "masked": secret, "protected": secret, "raw": True} for key, value, secret in (
        ("CI_REGISTRY", REGISTRY, False),
        ("CI_REGISTRY_IMAGE", f"{REGISTRY}/{PROJECT}", False),
        ("CI_REGISTRY_USER", CI_USER, False),
        ("CI_REGISTRY_PASSWORD", CI_PASSWORD, True),
        ("GITOPS_TOKEN", gitops["token"], True))]
    # a file: git in the deploy job trusts GitLab's certificate
    variables.append({"key": "GIT_SSL_CAINFO", "value": (CERTS / "ca.crt").read_text(), "variable_type": "file",
                      "masked": False, "protected": False, "raw": True})
    for variable in variables:
        key = variable["key"]
        exists = api.call("GET", f"{project}/variables/{key}", ok=(200, 404))[0] == 200
        api.call(*(("PUT", f"{project}/variables/{key}") if exists else ("POST", f"{project}/variables")), variable)


def setup_runner(api: Api) -> None:
    # GitLab shows a runner's token only once, so each run replaces the runner
    for runner in api.call("GET", "/runners/all?type=instance_type&per_page=100")[1]:
        if runner["description"] == RUNNER:
            api.call("DELETE", f"/runners/{runner['id']}")
    token = api.call("POST", "/user/runners", {
        "runner_type": "instance_type", "description": RUNNER, "run_untagged": True})[1]["token"]
    config = (HERE / "runner-config.toml").read_text(encoding="utf-8")
    config = config.replace("@TOKEN@", token).replace("@CERTS_D@", str(CERTS / "certs.d"))
    # the runner reloads a changed file by itself
    compose("exec", "-T", "gitlab-runner", "sh", "-c", "umask 077; cat > /etc/gitlab-runner/config.toml", input=config)


def main() -> None:
    if sys.argv[1:] not in ([], ["--accept-nexus-eula"]):
        sys.exit(f"usage: {sys.argv[0]} [--accept-nexus-eula]")

    step("Certificates")
    certificate = CERTS / "tls.crt"
    before = certificate.read_bytes() if certificate.is_file() else None
    subprocess.run([sys.executable, str(ROOT / "certs/create.py")], check=True)

    step("Starting the containers (GitLab's first start takes several minutes)")
    compose("up", "-d", "--wait", "--wait-timeout", "1500")
    if before not in (None, certificate.read_bytes()):
        compose("restart", "proxy")  # it reads the files at start only
    nexus_url = f"https://{compose('port', 'proxy', '8481', capture=True)}"
    gitlab_url = f"https://{compose('port', 'proxy', '8929', capture=True)}"
    registry = compose("port", "proxy", "5000", capture=True)

    setup_nexus(nexus_url, bool(sys.argv[1:]))

    step("GitLab: API token (starts a Rails process, takes a minute)")
    api = Api(f"{gitlab_url}/api/v4", {"PRIVATE-TOKEN": root_token()})
    try:
        step(f"GitLab: project root/{PROJECT}")
        api.call("PUT", "/application/settings", {"signup_enabled": False})
        setup_project(api)
        step("GitLab: runner")
        setup_runner(api)
    finally:
        api.call("DELETE", "/personal_access_tokens/self")

    print(f"""
Done. The browser warns until it trusts {CERTS / 'ca.crt'} (docs/technical-reference.md, "TLS").
  GitLab  {gitlab_url}  root / bm-Local-4711 (or your GITLAB_ROOT_PASSWORD of the first start)
  Nexus   {nexus_url}  admin / {NEXUS_PASSWORD}
Start the pipeline (it runs what is committed; sign in as root):
  git config http.{gitlab_url}/.sslCAInfo {CERTS / 'ca.crt'}      # once: trust the local CA
  git remote add gitlab-local {gitlab_url}/root/{PROJECT}.git      # once
  git push --force gitlab-local HEAD:{BRANCH}
Pull an image it has pushed (tag = the first 12 characters of the commit):
  docker login -u {CI_USER} {registry}
  docker pull {registry}/{PROJECT}/author-service:<tag>""")


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as e:
        sys.exit(e.returncode)
