---
title: Quarkus
description: The Admin UI and the chat on Quarkus — the same screens as on Spring Boot, what the first cut covers and what it leaves out.
---

# Quarkus

The Admin UI runs on Quarkus as well as on Spring Boot. Both applications serve the same
screens from the same code: the screens, the guards and the runtime's setup are plain Java
(`mc-agent-admin-ui-service`, `mc-agent-chat-ui-service`, `mc-workflow-admin-ui-service`,
`mc-agent-host`, `mc-agent-workflow-host`), and the modules
under `agents/platform/quarkus/` only connect them to CDI and Vert.x.

```bash
mvn -f agents/pom.xml install -DskipTests
mvn -f agents/platform/quarkus/mc-agent-quarkus-admin-ui-app/pom.xml quarkus:dev
```

or, built once, `java -jar agents/platform/quarkus/mc-agent-quarkus-admin-ui-app/target/quarkus-app/quarkus-run.jar`.
The Admin UI is on `http://localhost:9090/admin/agents`, the chat on `/chat`. It needs
`MINDCONNECT_ENCRYPTION_SECRET_KEY` (16, 24 or 32 characters), as the Spring application does.

## Settings

A setting has the name it has on Spring Boot: `mindconnect.<key>` in `application.properties`,
as a system property or as an environment variable (`MINDCONNECT_DATA_BASE_DIR`). Plugins are
found on the class path, so a dependency on a store or a tool module is all it takes to add one.

## Persistence

`mindconnect.persistence.kind` (`MC_PERSISTENCE`) is `file`, the default, or `postgres`, as on
Spring Boot, with the same settings (`mindconnect.datasource.url`, `.username`, `.password`, or
`MC_POSTGRES_URL`, `MC_POSTGRES_USER`, `MC_POSTGRES_PASSWORD`) and the same tables: a database
either application has written the other one reads. The stores, the pool and the driver come
with `mc-agent-postgres-bundle`; with `file` no connection is opened.

The vector stores follow it through `mc-vector-store-file` and `mc-vector-store-pgvector`: with
`file` their records and vectors are files under the data directory, with `postgres` rows of
the database, the vectors in a pgvector table. A database without the `vector` extension, whose
user may not create it, keeps the records and says so once in the log and on the Vector Stores
page: the vectors then stay in files under the data directory.

## The modules

One module per Spring counterpart; the [module list](./modules.md#platformquarkus) has a line
for each.

| Quarkus | Spring Boot |
|---------|-------------|
| `mc-agent-quarkus-ui-endpoint` | the Semantic UI's adapter for Spring MVC |
| `mc-agent-quarkus-session` | `mc-agent-starter-session` |
| `mc-agent-quarkus-security` | `mc-agent-security` |
| `mc-agent-quarkus-namespace` | `mc-agent-starter-namespace` |
| `mc-agent-quarkus-chat-ui` | `mc-agent-chat-ui-rest` |
| `mc-agent-quarkus-workflow` | `mc-agent-starter-workflow` |
| `mc-agent-quarkus-mcp-export` | `mc-mcp-export-rest`, `mc-mcp-export-admin-ui-rest` |
| `mc-agent-quarkus-admin-ui` | `mc-agent-admin-ui-rest` |
| `mc-agent-quarkus-admin-ui-app` | `mc-agent-admin-ui-app` |

## What the first cut leaves out

The Quarkus application is for one trusted user on their own machine.

- **No sign-in.** Every request is the development user (`mindconnect.auth.dev-user`); the
  application refuses to start with `mindconnect.auth.enabled=true`. No OIDC, no CSRF
  protection, no API tokens.
- **No tool path confinement**: `mindconnect.tools.namespace-confined` is not read.
- **No REST or Responses API, no voice**, no screens of the in-process MCP gateway, no OAuth
  sign-in at a provider. The menu's **API** entry leads nowhere. The workflow screens are
  there (`/workflow-admin`); the workflow REST API (`/api/workflows`) is not. Of the API only
  the [MCP exports](./mcp.md#our-own-tools-served-over-mcp) are served (`/api/mcp/{name}`),
  to every caller as the development user.
- **No LLM configs from properties**, no branding per host name, no registry sources from
  properties; of the seeds, the agents, tools and skills of `mc-agent-seeds` and the
  workflows of `mc-agent-seeds-workflow`.

For anything beyond that, run the [Spring Boot](./spring-starter.md) application.
