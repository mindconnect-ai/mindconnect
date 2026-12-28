---
title: Postgres
description: Every store in Postgres — setup, data sources and pools, how the data lies in the tables, what stays on disk, moving an installation, testing against a database.
---

# Postgres

Demos: the Postgres tests of `SessionPersistenceDemoTest`, `ManagementPersistenceDemoTest` and
`MixedPersistenceDemoTest` in `agents/demo/mc-agent-settings-demo`.

Needs: [the `-pg` modules and the Postgres driver](../dependencies.md#add-ons-without-a-bundle), or
`mc-agent-starter-postgres` in Spring Boot.

:::info Since 0.3.0
Postgres persistence ships from version **0.3.0** on. Earlier releases have the file and in-memory
stores only.
:::

## Setup

With `persistence.kind=postgres` every store is served by its Postgres adapter; how to say so — in
code, as properties, in Spring or with `MC_PERSISTENCE` in the shipped apps — and which modules the
class path needs is on [Choosing where data is stored](./index.md). In a Spring application two
starters in `agents/platform/spring/` stand behind the switch — `mc-agent-starter-file` and
`mc-agent-starter-postgres`; an application has both on the class path and the property decides
which one configures the stores. The Admin UI, the agent server and the standalone workflow admin
app all honour it.

What happens on start:

- Each store creates its tables if they are missing — `CREATE TABLE IF NOT EXISTS`, plus
  `ADD COLUMN IF NOT EXISTS` for columns a later version declares. There is nothing to run by hand
  before the first start; a plain Postgres without extensions is enough. What a new version changes
  in the stored data itself is a [migration](./migrations.md).
- The bundled [initial data](../initial-data.md) — agent definitions, LLM configs, skills, example
  workflows — is seeded into the database exactly as it would be seeded into files: into the
  start-up namespace at start, into every other namespace on its first use, and only what the
  namespace never had (`mc_installed_seed` remembers what it had).
- Uploaded files go to the database as well (`mc_file`, content as `bytea`) unless
  `file-store.persistence` names another store.

## Data sources and pools

A store reaches its database through a data source from the `DataSourceService` (module
`mc-jdbc-plugin`). The default one is `datasource.url`, `.username`, `.password` and `.pool-size`
(default 10), formerly `postgres.*`; in code a `DataSourceSetting` (a fragment; the settings demo's
tests make theirs the same way, in `DemoDatabase`):

```java
DataSourceSetting.of("jdbc:postgresql://db/app", "app", password)
```

`HikariDataSourcePlugin` opens one HikariCP pool per data source on first use, shared by every
store that works on it. In Spring the default data source is a pool of the runtime's own, opened from `mindconnect.datasource.*` and handed to the application as the bean
`mindconnectDataSource` where the application declares no `DataSource`; a `DataSource` bean of the application's
own stays the application's and is not taken over (a `Plugin` bean that provides a `DataSource` gives the runtime one).

A store that names another data source (`persistence.<store>.datasource`) gets a pool of its own.
A named data source takes what it leaves out from the default — `DataSourceSetting.of(url)` keeps
the default's user, password and pool size, and `withUsername`, `withPassword` and `withPoolSize`
set them for it alone. The example with the LLM traces in a database of their own is on
[One store somewhere else](./index.md#one-store-somewhere-else).

## How the data is stored

Each domain object is one row: the whole object as a **JSONB document**, with the few values a query
filters, sorts or lists by as ordinary columns beside it — the id, a namespace, a name, a sequence
number, a timestamp. The document is the truth and the columns are the index; both are written in
the same statement. The namespace column is part of every primary key and every query, so two
processes bound to different namespaces can share one database. A document in the database is the
same JSON the file store would have written, rendered by the runtime's `ObjectMapper` (in Spring the bean
`mindconnectObjectMapper`, not the application's).

| Table | Holds | Created by |
|-------|-------|------------|
| `mc_managed_agent` | stored agents | `mc-agent-management-pg` |
| `mc_session`, `mc_session_message`, `mc_session_message_seq` | sessions, their messages, each session's last place | `mc-agent-session-pg` |
| `mc_session_steering` | the messages waiting to steer a session | `mc-agent-session-pg` |
| `mc_todo_list` | todo lists | `mc-agent-tools-todo-pg` |
| `mc_llm_call_trace` | LLM call traces | `mc-agent-plugin-llmtrace-pg` |
| `mc_skill` | stored skills | `mc-agent-management-skill-pg` |
| `mc_user_memory` | what agents remember about a user | `mc-agent-tools-usermemory-pg` |
| `mc_llm_config`, `mc_llm_price` | LLM configs (credentials encrypted) and prices | `mc-llm-management-pg` |
| `mc_workflow`, `mc_workflow_instance`, `mc_workflow_import` | workflow definitions, suspended runs, the one-time import from files | `mc-workflow-persistence-pg` |
| `mc_file` | uploads | `mc-file-store-pg` |
| `mc_vector_store_template`, `mc_vector_store_instance`, `mc_vector_store_member`, `mc_vector_store_index` | the vector stores' registry: templates, stores, their members, the index definitions | `mc-vector-store-pgvector` |
| `mc_embedding`, `mc_embedding_field` | the embedding index, where the database has pgvector | `mc-vector-store-pgvector` |
| `mc_embedding_chat`, `mc_embedding_chat_field` | the index of the files attached to chats, apart from the rest | `mc-vector-store-pgvector` |
| `mc_mcp_server`, `mc_mcp_schema_cache`, `mc_mcp_server_import` | registered MCP servers, the tool lists read from them, the one-time import from files | `mc-mcp-gateway-pg` |
| `mc_mcp_export` | the MCP exports: which tools an endpoint of our own offers | `mc-mcp-export-pg` |
| `mc_registry_source` | the configured registries | `mc-agent-registry-pg` |
| `mc_extension_activation`, `mc_extension_brand_activation` | which extensions a namespace, or a brand, switched on or off | `mc-extension-pg` |
| `mc_installed_seed` | which initial data a namespace had | `mc-extension-pg` |
| `mc_migration` | the migration log | `mc-agent-migration-pg` |
| `mc_namespace` | the namespaces | `mc-namespace-pg` |
| `mc_user`, `mc_user_preference`, `mc_user_tool`, `mc_notification` | users, their preferences, their own tool bindings, their notifications | `mc-user-pg` |
| `mc_api_token` | API tokens (the secret as a hash) | `mc-user-pg` |
| `mc_connection`, `mc_oauth_provider` | the accounts users attached, and the OAuth app registrations they sign in through | `mc-credentials-pg` |
| `mc_task`, `mc_shared_state` | the turns' task queue and the order of each session's turns, with `task-queue.persistence=postgres` | `mc-agent-session-pg` (`JdbcTaskQueuePlugin`), schema in `mc-task-queue-jdbc` |

The tables of users, namespaces, API tokens, connections, OAuth providers, brand activations and
the task queue are installation-wide: they have no namespace in their key.

A table is created by the store in the module named, when its plugin or the Postgres starter
builds the store; a module that is not on the class path creates nothing. Three more modules have tables that no
plugin of this repository creates — a host that builds the store calls its `initSchema()`:
`mc_shared_lock` (`mc-shared-lock-pg`), `mc_mail_head` and `mc_mail_window` (`mc-mail-index`),
`mc_mail_view` and `mc_mail_view_import` (`mc-mail-views`). `mc_channel`, `mc_channel_event` and
`mc_task_schedule` are schemas of `mc-task-queue-jdbc` the agent runtime does not use.

`mc_agent_definition`, `mc_agent_session`, `mc_message` and `mc_conversation_summary`, where the earlier
runtime kept agents and sessions, are no longer written; the migrations read them. The small JDBC layer underneath — `Sql`, `Row`, `DocumentTable` — lives in
`common/mc-jdbc`; the adapters are the `*-pg` modules beside their core module, the Spring wiring is
`mc-agent-starter-postgres`.

One list is read without touching a document at all: `LlmCallTraceRepository.findHeadersBySession`
returns `LlmCallTraceHeader` — a view the aggregate implements itself — straight from the columns.

## What stays on disk

The file stores step back, but `mindconnect.data.base-dir` still exists for what has no database
form: workflow scratch files, code-execution mounts, and the embedding index where the database has
no pgvector.

The vector stores keep nothing on disk as long as the database has the pgvector extension: their
registry is in `mc_vector_store_template` and `mc_vector_store_instance` (filled once per namespace
from `vector-stores/templates|instances`), and their vectors in `mc_embedding` of the application's
own database, which needs no URL of its own. A plain `postgres:16-alpine` has no pgvector; then the
index is on files, under `<data dir>/<namespace>/embeddings`, with a warning at start. Install
pgvector into the image — for an existing Alpine data directory an Alpine build, since a Debian
image changes the text collation — see [Knowledge](../knowledge.md#the-embedding-index).

## Moving an installation

There is no automatic migration from files to Postgres. A fresh Postgres start seeds the bundled
defaults; your own agents, sessions and conversations would need to be re-created or copied by a
script through the two adapter families — both speak the same JSON, so that script is a
read-and-save loop.

Workflows are the exception: the first time a namespace is used on Postgres, the definitions and
suspended runs the file stores kept under `<data dir>/<namespace>/workflows` are imported, when
`mc_workflow` and `mc_workflow_instance` have nothing for the namespace yet. Once — a row in
`mc_workflow_import` records it, so what is deleted later stays deleted — and the files are left
where they are.

## Testing against Postgres

The adapter tests and the settings demo's Postgres parts run against a real Postgres and skip
themselves when none answers on `localhost:5433`:

```bash
podman run -d -p 5433:5432 -e POSTGRES_PASSWORD=test pgvector/pgvector:pg17-trixie
```

Override with `MC_JDBC_TEST_URL`, `MC_JDBC_TEST_USER`, `MC_JDBC_TEST_PASSWORD`.

## Next

- [Migrations](./migrations.md) — what a new version changes in stored data.
- [A store of your own](./custom-store.md) — another database behind the same ports.
- [How persistence works](./how-it-works.md).
