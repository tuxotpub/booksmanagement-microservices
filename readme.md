# Books Manager

Welcome! This guide helps you get started with the project. You don't need to know everything on day one.
Read it from top to bottom once, get the app running on your computer, and come back to it when you have questions.

---

## 1. What does this app do?

Books Manager is a small library app. It keeps track of two things:

- **Authors**: people who write books (ISNI, name, surname, email).
- **Publications**: books (ISBN, title, description, release date).

Authors are known by their **ISNI** (International Standard Name Identifier) and books by their
**ISBN**. Both are given once, when the author or book is created, and cannot be changed afterwards. The app's
internal database numbers never leave the programs.

An author can write many books, and a book can have many authors.

Everybody can **look at** authors and books. To **change** something, you must log in:

| Who | What they can do |
|---|---|
| Visitor (not logged in) | Look at authors and books |
| **Librarian** | Add, change and delete everything |

Authors are only data in the app: they don't log in.

> **Project note:** Books Manager has no real business purpose. It is a **know-how incubator**: the library domain
> is deliberately small so the focus stays on *how* the system is built. More microservice patterns for
> **performance, high availability and scalability** will be added over time, so expect the architecture to grow.

---

## 2. The big picture

The app is split into a few small programs that talk to each other. Here is the path a click takes:

![From your browser to the web page, Traefik, the two services, their databases and Kafka](docs-images/arch_overview.png)

The services use Kafka to tell each other about changes, and to answer them.

What each part is:

| Part | What it is, in simple words |
|---|---|
| **author-service** | Program that stores and manages authors. Addresses in code: `/api/authors` (reading, open to everyone) and `/api/admin/authors` (changing, librarians only). |
| **publication-service** | Program that stores and manages books. Addresses in code: `/api/books` (reading, open to everyone) and `/api/admin/books` (changing, librarians only). |
| **booksmanagement-common** | Shared code that both programs use (error messages, logging, security). |
| **frontend-spa** | The website you click on. In Docker: http://localhost:4400. |
| **frontend-spa-react** | The *same* website, written with React and Material UI instead of Angular. In Docker: http://localhost:4500. |
| **frontend-mfe** | The *same* website, built in a different way (split into small pieces). Kept for comparison. In Docker: http://localhost:4300. |
| **PostgreSQL** | The databases. Each service has its own (in Docker Compose they all run in one PostgreSQL container). |
| **Kafka** | A message system. Each service uses it to tell the other about changes, and to answer them. |
| **Debezium** | A helper that reads new change messages from each database and puts them into Kafka. (The answers are sent by the services themselves.) |
| **Keycloak** | The login server. It handles login and passwords. Only librarians log in. |
| **Traefik** | The "front door". The websites ask it for data (the APIs), and it sends each request to the right program. The websites themselves are not behind it: each has its own address. |
| **Mailpit** | A fake email inbox. Emails sent by the app (for example "reset your password") land here, not in a real inbox. |

### Why two services and two databases?

Each service owns its own data. The author-service never reads the books database directly, and the other way
round. This keeps the services independent: you can change or restart one without breaking the other.

The downside: when you link an author to a book, **both** services must learn about it. Both tell each other through
Kafka messages (if Kafka or the other service is down, the messages wait in the *outbox* and are sent later). That's why a new link first shows the
status **PENDING** (waiting) and, a moment later, **CONFIRMED**. If the other side says "this book doesn't exist",
the link becomes **REJECTED**; edit the author to remove it.

---

## 3. Tools you need

Install these before you start:

| Tool | Version | What for |
|---|---|---|
| **Git** | any | Download the code |
| **Java (JDK)** | **25** | Build and run the backend |
| **Docker** + Docker Compose | recent | Run the whole app with one command |
| **Node.js** + npm | recent LTS | Only if you work on the website |
| **Python** | 3.10+ | Only for the Kubernetes and pipeline scripts (`k8s/kind/*.py`, `ci/*.py`) and `arc42/render.py` (draws the diagrams; needs Docker too) |
| An IDE | – | IntelliJ IDEA is recommended (good Java and Kotlin support) |

You do **not** need to install Maven: the project brings its own (`./mvnw`).

> **Tip:** If the build fails with `release version 25 not supported`, your computer is using an older Java.
> Point `JAVA_HOME` to your Java 25 folder, for example:
> ```bash
> export JAVA_HOME=~/.jdks/zulu25.38.201-ca-jdk25.0.5.1-linux_x64
> ```

---

## 4. Get it running

### Option A: run everything with Docker (recommended for your first day)

From the project folder:

```bash
docker compose up -d --build     # everything: services, databases, login, the three versions of the website
```

The first time takes several minutes (it downloads and builds a lot). When it's done, open:

| What | Address |
|---|---|
| The website | http://localhost:4400 |
| The website, React version | http://localhost:4500 |
| The website, micro-frontends version | http://localhost:4300 |
| The APIs (through Traefik) | http://localhost:4200/api/authors, http://localhost:4200/api/books |
| Login server admin (user `admin`, password `admin`) | http://localhost:8180/admin |
| Fake email inbox | http://localhost:8025 |
| API documentation (author-service) | http://author-service.localhost:4200/swagger-ui.html |
| API documentation (publication-service) | http://publication-service.localhost:4200/swagger-ui.html |
| Traefik dashboard | http://localhost:8080/dashboard/ |
| Grafana: logs, metrics and traces of both services (user `admin`, password `admin`) | http://localhost:3000 |
| Kafka UI: topics, messages, consumer groups, connectors (optional: `docker compose --profile kafka-ui up -d kafka-ui`) | http://localhost:8090 |
| Redis cache (being evaluated; start with `CACHE_TYPE=none docker compose up -d` to do without it; [details](technical-reference.md#redis-cache)) | no web page |
| Read replica: a second database server for reading (optional: `DB_REPLICA_ENABLED=true docker compose --profile replica up -d`; [details](technical-reference.md#read-replica)) | no web page |

The API documentation shows the reading part ("Catalog", open to everyone). The description of the changing part is
for librarians only, so the API documentation page cannot load it ("Administration" in the list at the top right
answers 401). Fetch it with a librarian's access token instead, for example:
`curl -H "Authorization: Bearer $TOKEN" http://author-service.localhost:4200/v3/api-docs/admin`.

**Test accounts** you can log in with:

| User | Password | Role |
|---|---|---|
| `librarian@bm.local` | `librarian` | Librarian: adds, edits and deletes authors and publications |

There is only one role, **librarian**. Everybody, even without logging in, can read the authors and publications.

Useful Docker commands:

```bash
docker compose ps              # what's running?
docker compose logs -f author-service   # show the logs of one program
docker compose down            # stop everything (your data is kept)
docker compose down -v         # stop everything AND delete all data (fresh start)
```

**With HTTPS** instead of HTTP: see [TLS](technical-reference.md#tls).

### Option B: run one service alone (fast, for backend work)

This starts the author-service in the `dev` environment: it starts the containers it needs (PostgreSQL, Kafka,
Keycloak) from `docker-compose.yaml` itself and fills an empty database with sample data. Docker needed.

```bash
./mvnw install -pl booksmanagement-common        # once: build the shared code
./mvnw -pl author-service spring-boot:run        # start the service on port 8081
```

Then try: http://localhost:8081/api/authors

There are three environments (Spring profiles), all on PostgreSQL: `dev` (the default of `spring-boot:run`, the
compose stack and the Helm chart; sample data), `stage` and `prod` (no sample data, database connection only from
`DATASOURCE_URL`/`DATASOURCE_USERNAME`/`DATASOURCE_PASSWORD`; `prod` traces 10 % of the requests). Only the tests use
an in-memory H2 database.

```bash
./mvnw -pl author-service spring-boot:run -Dspring-boot.run.profiles=stage
```

### Option C: work on the website

```bash
cd frontend-spa
npm install
npm start          # http://localhost:4200
```

The website needs the two services running on ports 8081 and 8082 (Option B, once per service). Port 4200 is also
the Docker setup's (Option A): stop that first (`docker compose down`), or move it with
`BM_HTTP_PORT=4280 docker compose up -d` and use it as the backend: `npm run start:gateway` (no Option B needed).
More details: [frontend-spa/README.md](frontend-spa/README.md), [frontend-spa-react/README.md](frontend-spa-react/README.md)
(the React version: same commands, `npm start` also on :4200) and [frontend-mfe/README.md](frontend-mfe/README.md).

### Option D: run everything on Kubernetes (kind)

The same app on a small Kubernetes cluster inside Docker ([kind](https://kind.sigs.k8s.io/)), installed with a Helm
chart. You need `kind`, `kubectl`, `helm` and Python 3 on top of Docker. It can run next to Option A: the addresses are the
same with 1 in front of the port (http://localhost:14400, http://localhost:14300, http://localhost:18180, …).

```bash
k8s/kind/up.py      # create the cluster and install everything (run it again after a code change)
k8s/kind/down.py    # delete the cluster and its data
```

Without Helm: `k8s/kubectl/up.py` and `k8s/kubectl/down.py` do the same with `kubectl` only
([k8s/README.md](k8s/README.md#without-helm)).

With `TLS=1 k8s/kind/up.py` the app uses HTTPS instead: [k8s/README.md](k8s/README.md#https).

It also installs **Headlamp**, a web dashboard for Kubernetes: http://localhost:18090. All the details are in
[k8s/README.md](k8s/README.md).

**GitOps** (how the build pipelines deploy): `GITOPS=github k8s/kind/up.py` installs **Argo CD** in the cluster
instead. Argo CD installs the app from the Git repository, with the images that the GitHub pipeline built, and
updates it by itself after every pipeline run on `main` (`GITOPS=gitlab`: the GitLab pipeline). For now the GitHub pipeline only runs by hand and only tests: it neither publishes images nor deploys. See
[k8s/README.md](k8s/README.md#gitops-with-argo-cd).

### See what the services do: logs, metrics, traces (Grafana)

The **logs, metrics and traces** of both services (and the traces and metrics of the Traefik gateway) end up in one
place. With Docker, open Grafana at http://localhost:3000 (`admin`/`admin`; on Kubernetes http://grafana.localhost:14200):

- **Dashboards → Books management → services overview**: requests per second, errors and response times per API
  endpoint, the messaging between the services, memory and CPU, and the latest logs and traces of both services.
- **Explore → Tempo**: one request as a timeline (a "trace"), from Traefik into the service that answers it. What the
  other service does with the change afterwards (it arrives through Kafka) is a trace of its own.
  From a trace you can jump to its log lines, and from a log line (its `trace_id`) to its trace.
- **Explore → Loki**: search all logs, for example `{service_name="author-service"} |= "NotFound"` or by the
  `correlationId` the API returned in `X-Request-Id`.

A small agent, `fluent-bit`, collects everything from the services and passes it to one container, `lgtm`
(grafana/otel-lgtm), which stores and shows it.
Details: [technical-reference.md](technical-reference.md#observability-of-the-services-opentelemetry).

### See how the Kubernetes cluster is doing (Grafana)

Only if you run the app on Kubernetes (option D). Open Grafana at http://grafana.localhost:14200 (`admin`/`admin`):

- **Dashboards → Books management → Kubernetes**: the nodes and pods, their CPU and memory, restarts, missing copies, events
  and the logs of all containers except the two services'.
- **Explore → Loki**: `{service_name="kubernetes-events"}` shows what Kubernetes did, for example why a pod didn't start.

Two other small programs, `otel-agent` and `otel-cluster`, collect this. They pass it to the same `lgtm` container.
Details: [k8s/README.md](k8s/README.md#observability-of-kubernetes).

### A dashboard for your Docker containers

Portainer, a web UI for Docker (an alternative to Docker Desktop), is optional; it only starts when you ask for it:

```bash
docker compose --profile tools up -d portainer     # then open https://localhost:9443
```

### Try the GitLab pipeline on your machine

Optional: your own GitLab with a runner, and Nexus, which stores the Docker images the pipeline builds (like a private
Docker Hub). They live in their own file, `docker-compose.ci.yaml`, and need about 9 GB of memory plus up to 12 GB for a
running job, so stop the app first (`docker compose stop`).

```bash
ci/local/setup.py      # starts and configures everything; the first time takes several minutes
```

The first run stops and asks you to accept the licence of Nexus; do that, then run it again. At the end it prints the
addresses, the logins and the `git push` command that starts the pipeline. GitLab is on https://localhost:8929, Nexus on
https://localhost:8481. Your browser warns about the certificate until you trust the local certificate authority: see
[TLS](technical-reference.md#tls).

- The pipeline tests, builds and pushes the images, then commits their tag to the project in your local GitLab. Don't
  push that `deploy: …` commit to GitHub or gitlab.com: it points to your local Nexus.
- No Argo CD follows the local GitLab, and the nightly browser tests need more memory than one job gets there.
- Stop: `docker compose -f docker-compose.ci.yaml stop`. Every pipeline run on the default branch adds images to Nexus; to
  delete everything: `docker compose -f docker-compose.ci.yaml down -v`.

---

## 5. Run the tests

```bash
./mvnw clean verify
```

This builds everything and runs all tests. It does **not** need Docker. Run it before you push your code.

Run only the tests of one service:

```bash
./mvnw -pl author-service -am test
```

Run one test class:

```bash
./mvnw -pl author-service -am test -Dtest=AuthorAdminControllerTest -Dsurefire.failIfNoSpecifiedTests=false
```

**Browser tests** (a robot clicks through the real website). The command builds and starts the
app in Docker first (the first time takes several minutes) and leaves it running:

```bash
./mvnw -Pe2e -pl e2e-tests verify
```

**Load test** (many simulated visitors at once; shows how much the app can take). Start the app without its limit per visitor first:

```bash
API_RATE_LIMIT=0 docker compose up -d
./mvnw -Pload -pl load-tests gatling:test
```

---

## 6. Find your way around the code

```
booksmanagement/
├── author-service/          Backend for authors (Java)
├── publication-service/     Backend for books (Kotlin)
├── booksmanagement-common/  Shared backend code (Java)
├── frontend-spa/            Website, version 1 (Angular)
├── frontend-spa-react/      Website, version 1 again (React + Material UI)
├── frontend-mfe/            Website, version 2 (Angular, split into pieces)
├── e2e-tests/               Browser tests (Java + Playwright)
├── load-tests/              Load tests (Java + Gatling)
├── keycloak/                Login server setup (users, roles)
├── debezium/                Setup for sending both databases' changes to Kafka
├── traefik/                 Setup of the "front door"
├── k8s/                     The same app on Kubernetes (kind + Helm chart, Argo CD for GitOps)
├── ci/                      Scripts the pipelines share (publish images, GitOps deploy, chart checks, E2E tests)
├── ci/local/                Setup of the local GitLab + Nexus (docker-compose.ci.yaml)
├── certs/                   Creates certificates for HTTPS on your machine (create.py)
├── .github/workflows/       GitHub Actions pipelines (build, nightly E2E tests)
├── .gitlab-ci.yml           GitLab CI/CD pipeline (its nightly E2E tests: .gitlab/e2e.yml)
├── Jenkinsfile              Jenkins pipeline (deploys with Docker Compose to a staging server)
├── Jenkinsfile.e2e          Jenkins pipeline of the nightly E2E tests
├── docker-compose.yaml      Starts all programs together (optional ones with --profile)
├── technical-reference.md   How it works in detail, and the microservices patterns
├── claude-code-handbook.md  How the Claude Code files work
├── arc42/                   Architecture documentation and the sources of all diagrams
└── docs-images/             Pictures shown in the documentation (generated, don't edit)
```

### Inside a service

Both services are built the same way (author-service in Java, publication-service in Kotlin). Once you understand one,
you understand the other. Let's look at `author-service/src/main/java/org/tuxotpub/booksmanager/author/`:

```
domain/          The heart: what an "Author" is and its rules. No database, no web code here.
application/     What you can DO with authors: create, update, delete, ...
adapter/
  inbound/       Ways IN to the app:  web/ (REST requests), messaging/ (Kafka messages)
  outbound/      Ways OUT of the app: persistence/ (database), messaging/ (outboxes: messages to Kafka)
config/          Settings and setup
```

**Simple rule to remember:** the inside (`domain`, `application`) doesn't know anything about the outside
(web, database, Kafka). The outside parts (`adapter`) plug into the inside. This is called *hexagonal
architecture* (or "ports and adapters"). It makes the core easy to test and easy to change.
Where the SOLID principles show up in this layout: arc42 chapter 8, section "SOLID principles"
(`arc42/chapters/08_crosscutting_concepts.adoc`).

The heart (`domain`) is modelled with *domain-driven design* (DDD): `Author` is an *aggregate*, the books it refers to are
*entities* inside it, and `Isni` / `Isbn` are *value objects*. What that means, with the rules behind it: same chapter,
section "Domain-driven design".

**Follow one request**, a good first exercise. Open these files in order:

1. `adapter/inbound/web/AuthorAdminController.java`: receives the HTTP request (a librarian saving an author;
   public reads are in `AuthorCatalogController`)
2. `adapter/inbound/web/AuthorDtoMapper.java`: turns the JSON into an `Author`
3. `application/service/AuthorService.java`: applies the business rules
4. `adapter/outbound/persistence/AuthorPersistenceAdapter.java`: saves it in the database

### Languages

- author-service, the shared module and the browser tests are written in **Java**.
- publication-service is written in **Kotlin**.
- The website is written in **TypeScript** (Angular; `frontend-spa-react` uses React).

---

## 7. Common tasks

### Add a new field (for example `birthDate` on Author)

You need to touch several places. Use an existing field (for example `surname`) as your example and follow it:

1. **Domain**: add the field to the `Author` class in `domain/Author.java` (field,
   `hasSameStateAs`, and every `new Author(...)` in it).
2. **Web**: add it to `AuthorDto`. `AuthorDtoMapper.java` is a MapStruct mapper: a field with the same name on both
   sides is mapped by itself (add `qualifiedByName = "trim"` for a text field), except when reading from `Author`: there add
   an `expression` like the one for `surname`; otherwise the build fails with
   "Unmapped target properties".
3. **Database code**: add it to `AuthorEntity` and `AuthorRow`; `AuthorEntityMapper.java` (MapStruct) maps a field with
   the same name by itself, but `updateFrom` needs an `expression` here too.
4. **Database table**: add the column in `src/main/resources/db/migration/V1__init_schema.sql`.
   Change both the table **and** its history table in `bm_aud`.
5. **Website**: update the data files in `frontend-spa`, `frontend-spa-react` and `frontend-mfe`.
6. **Tests**: add or update tests.

> ⚠️ **Don't add new migration files** (`V2__...`) as long as the product is not in production: always change
> `V1__init_schema.sql`. The app refuses to start on a database created with the old version of that file, so
> recreate it afterwards with `docker compose down -v` (this deletes all data).

### Something changed in one service?

The two services mirror each other on purpose: they solve the same problem once in **Java** (`author-service`) and once
in **Kotlin** (`publication-service`), so you can compare the two languages. A change in one usually needs the same
change in the other. How the languages differ: [arc42, chapter 8](arc42/chapters/08_crosscutting_concepts.adoc),
"Java and Kotlin compared".

### Something changed in the website?

There are three versions of the website. A change usually goes into **all of them**: `frontend-spa`, `frontend-spa-react` and `frontend-mfe`.

---

## 8. Good habits in this project

- **Run `./mvnw clean verify` before pushing.**
- **Error messages shown to users must be safe**: no technical details, no stack traces, no database messages.
- **Logs**: use `log.info("Created author {}", id)` with `{}`, not string joining with `+`.
  Never log personal data like emails; log ids instead.
- **Write tests** next to the code you change. Look at the existing tests in the same folder for examples.
- **Ask questions!** If something is unclear, ask a teammate. Unclear docs are a bug: help us fix them.

---

## 9. Problems and fixes

| Problem | Fix |
|---|---|
| `release version 25 not supported` | Use Java 25 (see section 3). |
| A website page shows no data | Are the services running? Check `docker compose ps`. |
| An author ↔ book link stays **PENDING** | Kafka or Debezium is not running, or a service can't send its answers (look for `retrying later` in `docker compose logs author-service publication-service`). Check `docker compose ps` and the logs of `connect`. |
| Login doesn't work after changing `keycloak/realm-booksmanagement.json` | The login setup is only loaded the very first time. Run `docker compose down -v` and start again (this deletes all data). |
| You want a completely fresh start | `docker compose down -v`, then `docker compose up -d --build`. |
| Port already in use | Another program is using it. Stop it, or change the port (for example `BM_HTTP_PORT=4201 docker compose up -d`). |

---

## 10. Learn more

When you're ready for the details:

- [technical-reference.md](technical-reference.md): how the services sync (Kafka, Debezium, outboxes), login and roles in
  detail, error handling, database migrations.
- `arc42/`: the architecture documentation. Run `arc42/render.py`, then open `arc42/build/arc42.html`. The sources
  of all diagrams are in `arc42/diagrams/`; the pictures in `docs-images/` are made from them, so don't edit those.
- [CLAUDE.md](CLAUDE.md): the full list of rules and conventions of the project.
- [claude-code-handbook.md](claude-code-handbook.md): how the Claude Code files (rules, skills, commands, agents, hooks) work.
- [frontend-spa/README.md](frontend-spa/README.md), [frontend-spa-react/README.md](frontend-spa-react/README.md) and [frontend-mfe/README.md](frontend-mfe/README.md): the website.

### Words you'll hear

| Word | Meaning |
|---|---|
| **API** | The addresses (like `/api/authors` for reading and `/api/admin/authors` for changing) that programs use to talk to each other. |
| **DTO** | The shape of the JSON data sent to and from the website. |
| **Entity** | A Java/Kotlin class that maps to a database table. |
| **Migration** | A SQL file that changes the database structure, run once, in order (we use Flyway). |
| **Kafka topic** | A named "mailbox" for messages, for example `publication.events`. |
| **Retry** | Trying a failed call again after a short wait, because many failures are only for a moment. |
| **Outbox** | A table where a service writes messages to send, together with its normal data, so nothing gets lost. |
| **Saga** | A change spread over several services, done step by step, and undone if a step fails. |
| **Token / JWT** | A digital "ID card" the website gets after login and sends with every request. |
| **Role** | What a user is allowed to do. There is only one: `librarian`. |
| **Audit (Envers)** | The database keeps a history of every change, in the `bm_aud` tables. |
