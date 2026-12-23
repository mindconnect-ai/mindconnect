---
title: Dependencies & bundles
description: What to put into the POM — the mc-bom import, the bundles and which level each is for, and the add-on modules that have no bundle.
---

# Dependencies & bundles

A program does not have to know the [modules](./modules.md). It imports the BOM
once, adds the one bundle of its [level](./choose-your-level.md), and an add-on
for each extra it wants.

## The BOM

`mc-bom` manages the version of every module, so no other entry names a
version:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>ai.mindconnect</groupId>
            <artifactId>mc-bom</artifactId>
            <version>0.9.0</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>
```

## The bundles

A bundle has no code, only dependencies, so it is declared with
`<type>pom</type>`:

```xml
<dependencies>
    <!-- An agent in my program: loop, sessions, model, built-in tools, stores on files. -->
    <dependency>
        <groupId>ai.mindconnect</groupId>
        <artifactId>mc-agent-bundle</artifactId>
        <type>pom</type>
    </dependency>
    <!-- Add-on: the tools of MCP servers, registered once and switched on per user. -->
    <dependency>
        <groupId>ai.mindconnect</groupId>
        <artifactId>mc-agent-mcp-bundle</artifactId>
        <type>pom</type>
    </dependency>
    <!-- Add-on: every store in Postgres, without Spring. -->
    <dependency>
        <groupId>ai.mindconnect</groupId>
        <artifactId>mc-agent-postgres-bundle</artifactId>
        <type>pom</type>
    </dependency>
</dependencies>
```

Take one of the first three, and the add-ons beside it where you want MCP servers or Postgres:

| Bundle | Level | What it brings |
|--------|-------|----------------|
| `mc-agent-bundle` | An agent in a plain Java program: the loop (`AgentLoopBuilder`) or sessions (`SessionRuntimeBuilder`) | Both builders; the model of an `LlmConfig` with our providers (`mc-agent-loop-llm`, `mc-llm-builder`, `mc-llm-model-standard`); the built-in file, bash and web tools (`mc-agent-tools-builtin`, `mc-agent-tools-web`) offered through `mc-agent-loop-tools`; tools from annotated methods (`mc-agent-loop-tool-annotation`); sessions and the turns' task queue on files (`mc-agent-session-file`, `mc-agent-session-taskqueue-file`). A loop-only program carries the session modules too: our own jars, no foreign one. |
| `mc-agent-management-bundle` | One installation for several users and namespaces, without Spring (`ManagementRuntimeBuilder`) | `mc-agent-bundle` and `mc-agent-management-builder`: users, namespaces, stored agents and skills, each user's own tools and the tool registry, on files. |
| `mc-agent-starter-bundle` | A Spring Boot application | The session starter with the stores on files (`mc-agent-starter-session`, `mc-agent-starter-file`), Pebble templates (`mc-agent-loop-pebble`) and JTokkit token counts (`mc-agent-plugin-jtokkit`), the built-in file, bash and web tools, the tools of MCP servers with the gateway's starter (`mc-agent-tools-mcp`, `mc-agent-starter-mcp`). |
| `mc-agent-mcp-bundle` | Add-on: MCP servers, beside `mc-agent-bundle` or `mc-agent-management-bundle` (the starter bundle has them already) | `McpServer` for a loop (`mc-agent-tools-mcp`); `McpGatewayPlugin` with its registrations on files (`mc-mcp-gateway`), the tool registry (`mc-agent-plugin-toolregistry`), and the users' own tools on files that switch a server on per user (`mc-user`, `mc-user-file`). |
| `mc-agent-postgres-bundle` | Add-on: every store in Postgres, beside `mc-agent-bundle` or `mc-agent-management-bundle`; in Spring Boot take `mc-agent-starter-postgres`, which brings it | The `-pg` module of every area — sessions, stored agents and skills, LLM traces, todo lists, user memories, migration log, namespaces, users, credentials, MCP registrations, uploaded files, LLM configurations, workflows — with `mc-jdbc-plugin` and the driver `org.postgresql:postgresql` (`<scope>runtime</scope>`). |

## Add-ons without a bundle

Everything else is one module, added by itself next to the bundle, without
a version and without `<type>pom</type>`:

| Add-on | Module(s) | Beside |
|--------|-----------|--------|
| A coding harness on a home directory ([guide](./coding-harness.md)) | `mc-agent-session-directory-builder` | `mc-agent-bundle` |
| Knowledge: vector stores and the `knowledge` tools ([guide](./knowledge.md)) | `mc-agent-tools-vector` with `mc-vector-store-file` (on files) or `mc-vector-store-pgvector` (in Postgres) | `mc-agent-management-bundle` or the starter |
| Documents: PDF, Word and text, also for the web tools ([tools](./built-in-tools.md#document-tools-mc-agent-tools-document)) | `mc-agent-tools-document` | any bundle |
| Code execution in containers | `mc-agent-tools-code` | any bundle |
| A headless browser | `mc-agent-tools-web-browser` | any bundle |
| Stored workflows as tools ([workflow engine](/workflow/overview)) | `mc-agent-tools-workflow`; in Spring Boot `mc-agent-starter-workflow` | any bundle |
| Todo lists, a user's memory | `mc-agent-tools-todo`, `mc-agent-tools-usermemory` | any bundle |
| Mail and calendar | `mc-agent-tools-mail` with `mc-mail-imap`; `mc-agent-tools-calendar` with `mc-calendar-caldav` | any bundle; the accounts are a user's. Both Admin UI applications bring them |
| Tests without a model ([guide](./testing.md)) | `mc-agent-loop-scripted-model`, `<scope>test</scope>` | any bundle |
| Postgres in Spring Boot ([guide](./persistence/index.md#what-the-class-path-must-contain)) | `mc-agent-starter-postgres` (brings `mc-agent-postgres-bundle`) | `mc-agent-starter-bundle` |
| Voice conversations over a WebSocket ([guide](./voice.md)) | `mc-agent-starter-voice` (brings `mc-agent-voice-websocket`) | `mc-agent-starter-bundle` with the REST API |
| Only some stores in Postgres, without Spring | one `-pg` module per store, see [below](#postgres-for-single-stores) | `mc-agent-bundle` or `mc-agent-management-bundle` |
| More for a Spring Boot server | `mc-agent-starter-namespace`, `mc-agent-starter-registry`, `mc-agent-starter-extension`, `mc-agent-starter-virtual-env` — see [the Spring Boot starters](#the-spring-boot-starters) | `mc-agent-starter-bundle` |

## The Spring Boot starters

Each starter is one dependency without a version; its auto-configuration does the rest. The bundle
brings the three after it. How a host uses them is on [Spring Boot](./spring-starter.md); every
property is on [Environment variables](./environment-variables.md#runtime-configuration-spring-properties).

| Module | What it brings | Needs | Main properties |
|--------|----------------|-------|-----------------|
| `mc-agent-starter-bundle` | A bundle (`<type>pom</type>`): the next three rows, Pebble, JTokkit, the built-in file, bash and web tools | `spring-boot-starter` or `spring-boot-starter-web` | — |
| `mc-agent-starter-session` | The runtime as beans: `LocalManagementRuntime`, `PluginRegistry`, the scope supplier, and the runtime's `ObjectMapper` under the qualifier `mindconnectObjectMapper` (the application's own mapper stays its own). Reads the application's `Plugin` beans and its tools, rules, skills and agents | a model, and stores: `mc-agent-starter-file` or `mc-agent-starter-postgres`, or `mindconnect.persistence.kind=memory` | `mindconnect.namespace` (`local`), `mindconnect.data.base-dir` (`data`), `mindconnect.persistence.kind` (`file`), `mindconnect.llm.configs.*`, `mindconnect.encryption.secret-key` |
| `mc-agent-starter-file` | The stores on files, and the users and API tokens on files | — | `mindconnect.persistence.kind=file`, `mindconnect.data.base-dir` |
| `mc-agent-starter-mcp` | The in-process MCP gateway: `McpGateway` and `McpRegistryAdmin`, as beans and as services of the runtime ([MCP servers](./mcp.md#in-spring)) | `mc-agent-tools-mcp` for the tools | `mindconnect.mcp.enabled` (`true`), `mindconnect.mcp.allow-process`, `.allow-docker`, `.container-runtime` (`auto`), `.catalog.enabled` (`false`) |
| `mc-agent-starter-postgres` | The stores in Postgres (`mc-agent-postgres-bundle`), the pooled data source, the users, API tokens and MCP registrations as tables | a Postgres database | `mindconnect.persistence.kind=postgres`, `mindconnect.datasource.url`, `.username`, `.password` |
| `mc-agent-starter-namespace` | Several namespaces: a strict scope, and two servlet filters that bind the namespace and the caller to each request — from `/ns/{namespace}/` in the path or the header `X-Mindconnect-Namespace`. Brings `mc-agent-security` and `mc-agent-api-rest` | a servlet web application; the file or Postgres starter for the users | `mindconnect.namespace` (the default namespace) |
| `mc-agent-security` | The parts for sign-in: `ApiAuthentication` for bearer tokens (a JWT of the identity provider or a personal API token), a `JwtDecoder`, the user record of who signed in. Brings Spring Security; the filter chains are the application's | the file or Postgres starter (not `memory`) | `mindconnect.auth.jwt.issuer-uri`, `mindconnect.auth.jwt.audiences`, `mindconnect.access.token-groups-claim` |
| `mc-agent-starter-registry` | [Registries](./registry.md): the store of the sources, the GitHub client, the installers for LLM configs, agents and skills | — | `mindconnect.registry.enabled` (`true`), `mindconnect.registry.default-source` |
| `mc-agent-starter-extension` | The extensions on the class path and their activation per namespace | — | `mindconnect.extensions.strict` (`false`), `mindconnect.extensions.disabled` |
| `mc-agent-starter-workflow` | Stored workflows as tools (`mc-agent-tools-workflow`), the steps that call agents and tools, runs in the scope of the request that started them | — | `mindconnect.workflow.agent-call-timeout` (`10m`) |
| `mc-agent-starter-voice` | The [voice](./voice.md) WebSocket endpoint (`mc-agent-voice-websocket`, which brings `mc-agent-api-rest`) | a servlet web application | `mindconnect.voice.enabled` (`true`), `mindconnect.voice.path` (`/api/voice`), `mindconnect.voice.browser-path` (`/chat/voice`), `mindconnect.voice.language` (`de`) |
| `mc-agent-starter-virtual-env` | The file tools, `bash` and `code_execute` work on a virtual environment server instead of this machine | that server | `mindconnect.virtual-env.client.url`, `mindconnect.virtual-env.client.issuer` |
| `mc-agent-starter-scripted-model` | The LLM provider `scripted`, a model without cost for a server under test | — | `mindconnect.llm.scripted.enabled` (`false`) |

## Postgres for single stores

`mc-agent-postgres-bundle` puts every store in Postgres. A program that keeps only some there, the
LLM traces say, takes the `-pg` modules of those stores instead
([One store somewhere else](./persistence/index.md#one-store-somewhere-else)):

| Area | Module |
|---|---|
| Sessions and messages | `mc-agent-session-pg` |
| Stored agents | `mc-agent-management-pg` |
| Skills | `mc-agent-management-skill-pg` |
| LLM traces | `mc-agent-plugin-llmtrace-pg` |
| Todo lists | `mc-agent-tools-todo-pg` |
| User memories | `mc-agent-tools-usermemory-pg` |
| Migration log | `mc-agent-migration-pg` |
| LLM configurations | `mc-llm-management-pg` |
| Workflows | `mc-workflow-persistence-pg` |

Each brings `mc-jdbc-plugin`, which makes one HikariCP pool per data source on first use. The driver
you add yourself, with a version unless your build manages one:

```xml
<dependency>
    <groupId>org.postgresql</groupId>
    <artifactId>postgresql</artifactId>
    <scope>runtime</scope>
</dependency>
```

Which jar holds what, level by level, is on [Modules](./modules.md).
