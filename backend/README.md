# Editorial Lab backend

[Русская версия](README.ru.md)

The Jmix 3 backend of Editorial Lab (Jmix 3.1.1, Spring Boot 4.1, Java 21, Gradle 9.8, base package `com.digitilius.editoriallab`).
Step 1.1 skeleton: the Jmix admin UI, the Authorization Server add-on (placeholder client only), Russian translation, PostgreSQL through Liquibase and Spring Boot Actuator.

## Build and test

```bash
./gradlew build          # compile, spotlessCheck (license headers), tests
./gradlew spotlessApply  # add missing license headers
```

Tests run on in-memory HSQLDB and need no database server.
Import and export tests run the real [Pandoc](https://pandoc.org/) executable: install Pandoc 3.14 (the version pinned in `deploy/Dockerfile` and CI), for example `brew install pandoc` on macOS. Set `EDITORIAL_PANDOC_EXECUTABLE` if it is not on `PATH`.

## Run locally

To run the whole stack (application, engine and both databases) use docker compose: see [deploy/README.md](../deploy/README.md).

Start a PostgreSQL 16 database, then:

```bash
EDITORIAL_DB_URL=jdbc:postgresql://localhost:5438/editlab \
EDITORIAL_DB_USER=editlab EDITORIAL_DB_PASSWORD=editlab \
./gradlew bootRun
```

The values above are the defaults. The application listens on port 8090 (`SERVER_PORT`).
Open <http://localhost:8090> and log in as `admin` / `admin` (a development-only seed user: change it before any real deployment).
`GET /actuator/health` returns `{"status":"UP"}` without authentication.

| Variable | Default | Purpose |
| --- | --- | --- |
| `EDITORIAL_DB_URL` | `jdbc:postgresql://localhost:5438/editlab` | JDBC URL |
| `EDITORIAL_DB_USER` | `editlab` | Database user |
| `EDITORIAL_DB_PASSWORD` | `editlab` | Database password (development default) |
| `SERVER_PORT` | `8090` | HTTP port |
| `EDITORIAL_BOOTSTRAP_CLIENT_SECRET` | `dev-only-change-me` | Secret of the placeholder OAuth client, which has no roles |
| `EDITORIAL_FILES_SIGNING_SECRET` | empty (random key at startup) | HMAC key of signed file URLs (`/files/**`), at least 32 characters; set it outside local development, otherwise issued image and export links stop working after a restart |
| `EDITORIAL_FILES_PUBLIC_BASE_URL` | empty (base URL of the request) | Absolute base URL of the core in signed file URLs, for example behind a reverse proxy |
