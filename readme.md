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

```
   You (web browser)
          │
          ▼
   Web page (Angular)  ──── login ────►  Keycloak (login server)
          │
          ▼
   Traefik (the front door: sends each request to the right place)
          │
    ┌─────┴──────────────┐
    ▼                    ▼
 author-service     publication-service      ← the two "backend" programs
    │                    │
    ▼                    ▼
 author database    publication database     ← each program has its own database
    │                    │
    ├──── gRPC ─────────►│                    ← authors → books: a direct call (retried, with a circuit breaker)
    │◄─── Kafka ─────────┘                    ← books → authors: messages
```

What each part is:

| Part | What it is, in simple words |
|---|---|
| **author-service** | Program that stores and manages authors. Addresses in code: `/api/authors` (reading, open to everyone) and `/api/admin/authors` (changing, librarians only). |
| **publication-service** | Program that stores and manages books. Addresses in code: `/api/books` (reading, open to everyone) and `/api/admin/books` (changing, librarians only). |
| **booksmanagement-common** | Shared code that both programs use (error messages, logging, security). |
| **publication-grpc-api** | The description (a `.proto` file) of the direct calls the author-service makes to the publication-service. |
| **frontend-spa** | The website you click on. |
| **frontend-spa-react** | The *same* website, written with React and Material UI instead of Angular. In Docker: http://react.localhost:4200. |
| **frontend-mfe** | The *same* website, built in a different way (split into small pieces). Kept for comparison. |
| **PostgreSQL** | The databases. Each service has its own. |
| **Kafka** | A message system. The publication-service uses it to tell the author-service about changes. |
| **Debezium** | A helper that reads new messages from the publication database and puts them into Kafka. |
| **gRPC** | A fast way for one program to call another directly. The author-service uses it to tell the publication-service about changes. |
| **Keycloak** | The login server. It handles login and passwords. Only librarians log in. |
| **Traefik** | The "front door". Requests for the website and the APIs arrive here and are sent to the right program. (The micro-frontend website has its own Traefik.) |
| **Mailpit** | A fake email inbox. Emails sent by the app (for example "reset your password") land here, not in a real inbox. |

### Why two services and two databases?

Each service owns its own data. The author-service never reads the books database directly, and the other way
round. This keeps the services independent: you can change or restart one without breaking the other.

The downside: when you link an author to a book, **both** services must learn about it. Books tell authors through
Kafka messages; authors tell books with a direct gRPC call (if the publication-service is down, the author-service
keeps the change and tries again later, see the *circuit breaker* below). That's why a new link first shows the
status **PENDING** (waiting) and, a moment later, **CONFIRMED**. If the other side says "this book doesn't exist",
the link is removed again.

---

## 3. Tools you need

Install these before you start:

| Tool | Version | What for |
|---|---|---|
| **Git** | any | Download the code |
| **Java (JDK)** | **25** | Build and run the backend |
| **Docker** + Docker Compose | recent | Run the whole app with one command |
| **Node.js** + npm | recent LTS | Only if you work on the website |
| **Python** | 3.10+ | Only for the Kubernetes and pipeline scripts (`k8s/kind/*.py`, `ci/*.py`) and `docs/arc42/render.py` |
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
docker compose up -d --build                              # the app: services, databases, login, the website
docker compose -f docker-compose.mfe.yaml up -d --build   # the second version of the website (optional)
```

The second version of the website is a separate set of programs with its own "front door", as if it were hosted
somewhere else. The first time takes several minutes (it downloads and builds a lot). When it's done, open:

| What | Address |
|---|---|
| The website | http://localhost:4200 |
| The website, second version (micro-frontends, needs `docker-compose.mfe.yaml`) | http://localhost:4300 |
| Login server admin (user `admin`, password `admin`) | http://localhost:8180/admin |
| Fake email inbox | http://localhost:8025 |
| API documentation (author-service) | http://author-service.localhost:4200/swagger-ui.html |
| API documentation (publication-service) | http://publication-service.localhost:4200/swagger-ui.html |
| Traefik dashboard | http://localhost:8080/dashboard/ (second website's Traefik: http://localhost:8088/dashboard/) |
| Grafana: logs, metrics and traces of both services (user `admin`, password `admin`) | http://localhost:3000 |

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
docker compose -f docker-compose.mfe.yaml down   # stop the second website
```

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
the Docker setup's (Option A): stop that first (`docker compose down`), or start with `npx ng serve --port 4201`.
More details: [frontend-spa/README.md](frontend-spa/README.md), [frontend-spa-react/README.md](frontend-spa-react/README.md)
(the React version: same commands, `npm start` also on :4200) and [frontend-mfe/README.md](frontend-mfe/README.md).

### Option D: run everything on Kubernetes (kind)

The same app on a small Kubernetes cluster inside Docker ([kind](https://kind.sigs.k8s.io/)), installed with a Helm
chart. You need `kind`, `kubectl`, `helm` and Python 3 on top of Docker. It can run next to Option A: the addresses are the
same with 1 in front of the port (http://localhost:14200, http://localhost:14300, http://localhost:18180, …).

```bash
k8s/kind/up.py      # create the cluster and install everything (run it again after a code change)
k8s/kind/down.py    # delete the cluster and its data
```

It also installs **Headlamp**, a web dashboard for Kubernetes: http://localhost:18090. All the details are in
[k8s/README.md](k8s/README.md).

**GitOps** (how the build pipelines deploy): `GITOPS=github k8s/kind/up.py` installs **Argo CD** in the cluster
instead. Argo CD installs the app from the Git repository, with the images that the GitHub pipeline built, and
updates it by itself after every pipeline run on `master` (`GITOPS=gitlab`: the GitLab pipeline). See
[k8s/README.md](k8s/README.md#gitops-with-argo-cd).

### See what the services do: logs, metrics, traces (Grafana)

The **logs, metrics and traces** of both services (and the traces and metrics of the Traefik gateway) end up in one
place. With Docker, open Grafana at http://localhost:3000 (`admin`/`admin`; on Kubernetes http://grafana.localhost:14200):

- **Dashboards → Books management → services overview**: requests per second, errors and response times per API
  endpoint, the messaging between the services, memory and CPU, and the latest logs and traces of both services.
- **Explore → Tempo**: one request as a timeline (a "trace"), from Traefik through author-service to publication-service.
  From a trace you can jump to its log lines, and from a log line (its `trace_id`) to its trace.
- **Explore → Loki**: search all logs, for example `{service_name="author-service"} |= "NotFound"` or by the
  `correlationId` the API returned in `X-Request-Id`.

A small agent, `fluent-bit`, collects everything from the services and passes it to one container, `lgtm`
(grafana/otel-lgtm), which stores and shows it.
Details: [docs/technical-reference.md](docs/technical-reference.md#observability-opentelemetry).

### A dashboard for your Docker containers

Portainer, a web UI for Docker (an alternative to Docker Desktop), is optional and separate from the app:

```bash
docker compose -f docker-compose.tools.yaml up -d     # then open https://localhost:9443
```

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

**Browser tests** (a robot clicks through the real website). The whole app must be running in Docker first:

```bash
docker compose up -d --build --wait
./mvnw -Pe2e -pl e2e-tests verify
```

---

## 6. Find your way around the code

```
booksmanagement/
├── author-service/          Backend for authors (Java)
├── publication-service/     Backend for books (Kotlin)
├── booksmanagement-common/  Shared backend code (Java)
├── publication-grpc-api/    Description of the gRPC calls between the services (.proto)
├── frontend-spa/            Website, version 1 (Angular)
├── frontend-spa-react/      Website, version 1 again (React + Material UI)
├── frontend-mfe/            Website, version 2 (Angular, split into pieces)
├── e2e-tests/               Browser tests (Java + Playwright)
├── keycloak/                Login server setup (users, roles)
├── debezium/                Setup for sending the publication database's changes to Kafka
├── traefik/                 Setup of the "front door"
├── k8s/                     The same app on Kubernetes (kind + Helm chart, Argo CD for GitOps)
├── ci/                      Scripts the build pipelines share (publish images, GitOps deploy, chart checks)
├── .github/workflows/       GitHub Actions pipeline
├── .gitlab-ci.yml           GitLab CI/CD pipeline
├── Jenkinsfile              Jenkins pipeline (deploys with Docker Compose to a staging server)
├── docker-compose.yaml      Starts all programs together (except the second website)
├── docker-compose.mfe.yaml  Starts the second website (micro-frontends) with its own front door
├── docker-compose.tools.yaml  Optional tools (Portainer)
└── docs/                    More detailed documentation
```

### Inside a service

Both services are built the same way (author-service in Java, publication-service in Kotlin). Once you understand one,
you understand the other. Let's look at `author-service/src/main/java/org/tuxotpub/booksmanager/author/`:

```
domain/          The heart: what an "Author" is and its rules. No database, no web code here.
application/     What you can DO with authors: create, update, delete, ...
adapter/
  inbound/       Ways IN to the app:  web/ (REST requests), messaging/ (Kafka messages)
  outbound/      Ways OUT of the app: persistence/ (database), messaging/ (send messages: gRPC calls to publication-service)
config/          Settings and setup
```

**Simple rule to remember:** the inside (`domain`, `application`) doesn't know anything about the outside
(web, database, Kafka). The outside parts (`adapter`) plug into the inside. This is called *hexagonal
architecture* (or "ports and adapters"). It makes the core easy to test and easy to change.
Where the SOLID principles show up in this layout: arc42 chapter 8, section "SOLID principles"
(`docs/arc42/chapters/08_crosscutting_concepts.adoc`).

**Follow one request**, a good first exercise. Open these files in order:

1. `adapter/inbound/web/AuthorAdminController.java`: receives the HTTP request (a librarian saving an author;
   public reads are in `AuthorCatalogController`)
2. `adapter/inbound/web/AuthorDtoMapper.java`: turns the JSON into an `Author`
3. `application/service/AuthorService.java`: applies the business rules
4. `adapter/outbound/persistence/AuthorPersistenceAdapter.java`: saves it in the database

### Languages

- author-service, the shared module and the browser tests are written in **Java**.
- publication-service is written in **Kotlin**.
- The website is written in **TypeScript** (Angular).

---

## 7. Common tasks

### Add a new field (for example `birthDate` on Author)

You need to touch several places. Use an existing field (for example `surname`) as your example and follow it:

1. **Domain**: add the field to the `Author` record in `domain/Author.java`.
2. **Web**: add it to `AuthorDto`. `AuthorDtoMapper.java` is a MapStruct mapper: a field with the same name on both
   sides is mapped by itself (add `qualifiedByName = "trim"` for a text field); otherwise the build fails with
   "Unmapped target properties".
3. **Database code**: add it to `AuthorEntity` and `AuthorRow`; `AuthorEntityMapper.java` (MapStruct) maps a field with
   the same name by itself.
4. **Database table**: add a new file `src/main/resources/db/migration/V<next number>__add_birth_date.sql`.
   Change both the table **and** its history table in `bm_aud`.
5. **Website**: update the data files in `frontend-spa`, `frontend-spa-react` and `frontend-mfe`.
6. **Tests**: add or update tests.

> ⚠️ **Never edit an old migration file** (`V1__...`, `V2__...`). The app checks them at start-up and refuses
> to start if one has changed. Always add a new file.

### Something changed in one service?

The two services mirror each other. A change in `author-service` usually needs the same change in
`publication-service`.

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
| An author ↔ book link stays **PENDING** | Kafka or Debezium is not running, or the author-service can't reach the publication-service (look for `Circuit breaker publication-service` or `retrying later` in `docker compose logs author-service`). Check `docker compose ps` and the logs of `connect`. |
| Login doesn't work after changing `keycloak/realm-booksmanagement.json` | The login setup is only loaded the very first time. Run `docker compose down -v` and start again (this deletes all data). |
| You want a completely fresh start | `docker compose down -v`, then `docker compose up -d --build`. |
| Port already in use | Another program is using it. Stop it, or change the port (for example `BM_HTTP_PORT=4201 docker compose up -d`). |

---

## 10. Learn more

When you're ready for the details:

- [docs/technical-reference.md](docs/technical-reference.md): how the services sync (Kafka and gRPC), login and roles in
  detail, error handling, database migrations.
- [CLAUDE.md](CLAUDE.md): the full list of rules and conventions of the project.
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
| **Circuit breaker** | A safety switch: after many failed calls it stops calling for a while (failing at once instead of waiting), then tries again carefully. |
| **Outbox** | A table where a service writes messages to send, together with its normal data, so nothing gets lost. |
| **Saga** | A change spread over several services, done step by step, and undone if a step fails. |
| **Token / JWT** | A digital "ID card" the website gets after login and sends with every request. |
| **Role** | What a user is allowed to do. There is only one: `librarian`. |
| **Audit (Envers)** | The database keeps a history of every change, in the `bm_aud` tables. |
