---
name: add-container
description: Checklist for adding (or removing/renaming) a container in the Docker compose stack together with its Helm chart counterpart (limits, networks, network policies, gateway or host port, volumes, docs, diagrams). Use whenever a new infrastructure component, tool, UI or service has to run in the stack.
argument-hint: "<name> <image or Dockerfile> [purpose, port, optional?]"
---

# Add a container to the stack

Arguments: $ARGUMENTS

Read `.claude/rules/deployment.md` and `.claude/rules/kubernetes-ci.md` first: they hold the rules, this is the order of work.
Good template for an optional tool: `kafka-ui` (compose service, `templates/kafka-ui.yaml`, `kafkaUi` in `values.yaml`).

Decide first (ask the user only if the request leaves it open): who talks to it and whom does it talk to, does the browser
reach it, does it keep data, does it always run or only on demand (no login = optional and loopback only)?

## Compose (`docker-compose.yaml`)

1. **Service entry:** pinned image version (never `latest`), `restart`, healthcheck, `depends_on` with
   `condition: service_healthy`, `logging: *logging`, `security_opt: no-new-privileges:true` unless it needs more. Optional → `profiles`.
2. **Limits:** `deploy.resources.limits` (CPU + memory). JVM heap settings must fit into the memory limit.
3. **Networks:** only those it talks on (comments at `networks:`). Update the member list there.
4. **Access:** an API goes through Traefik (labels, network `backend`). Anything else publishes a host port with a variable
   (`${X_HTTP_PORT:-…}`): tooling on loopback, a UI on `BM_PUBLIC_IP`.
5. **Data:** a named volume in `volumes:`.
6. **File header:** URL, how to start it if optional, and the totals of CPU and memory.
7. **Local runs:** if a service started with `spring-boot:run` needs it, add it to `spring.docker.compose.start.arguments` in
   **both** `application-dev.properties` (naming a service there starts it even without its profile).

## Helm chart (`k8s/helm/booksmanagement/`)

8. **`values.yaml`:** same image version, `resources` with the same memory limit (no CPU limit), `enabled: false` if optional.
9. **Template:** own file or the matching one, with the `bm.*` helpers (`_helpers.tpl`), probes, `runAsNonRoot`, dropped
   capabilities. Data → StatefulSet with a volume. Fixed resource name = compose service name.
10. **`networkpolicies.yaml`:** ingress is denied by default. Add its own rule **and** add it as a source to every component it
    calls. Update the overview comment at the top.
11. **Access:** `HTTPRoute` with a `*.localhost` host (helper `bm.hostRoute`), or a NodePort plus the port mapping in `k8s/kind/cluster.yaml`
    (compose port + 10000; an existing kind cluster must be recreated for it).
12. **Configuration files** are shared through symlinks in `files/`, never copied.
13. **Regenerate** `k8s/helm/booksmanagement.yaml` with the command in its header and keep the header.

## Own image (only if it is built here)

14. A Dockerfile, `bm/<name>:1.0`, and the module in `.dockerignore`/the CI jobs as `deployment.md` and `kubernetes-ci.md` describe.
    Add the image to the list in `k8s/kind/up.py`; `ci/publish-images.py` finds `bm/*` images in the compose file itself.

## Finish

15. **Docs:** skill `sync-docs` (row "container").
16. **Verify:** `docker compose config -q` (optional ones: with `--profile <name>`) and `python3 ci/check-charts.py`. Starting the container
    is the real test: ask before starting or rebuilding the whole stack.
17. Run the `deployment-parity-checker` agent if the user wants a review.

Removing a container = the same list backwards. Never delete its volume without asking.
