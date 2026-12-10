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
            <version>@mc.version@</version>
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
| Knowledge: vector stores and the `knowledge` tools ([guide](./knowledge.md)) | `mc-vector-store-tools` (brings the pgvector index, `mc-vector-store-pgvector`) | `mc-agent-management-bundle` or the starter |
| Documents: PDF, Word and text, also for the web tools ([tools](./built-in-tools.md#document-tools-mc-agent-tools-document)) | `mc-agent-tools-document` | any bundle |
| Code execution in containers | `mc-agent-tools-code` | any bundle |
| A headless browser | `mc-agent-tools-web-browser` | any bundle |
| Stored workflows as tools ([workflow engine](/workflow/overview)) | `mc-agent-tools-workflow`; in Spring Boot `mc-agent-starter-workflow` | any bundle |
| Todo lists, a user's memory | `mc-agent-tools-todo`, `mc-agent-tools-usermemory` | any bundle |
| Mail and calendar | `mc-agent-tools-mail` with `mc-mail-imap`; `mc-agent-tools-calendar` with `mc-calendar-caldav` | any bundle; the accounts are a user's |
| Tests without a model ([guide](./testing.md)) | `mc-agent-loop-scripted-model`, `<scope>test</scope>` | any bundle |
| Postgres in Spring Boot ([guide](./persistence/index.md#what-the-class-path-must-contain)) | `mc-agent-starter-postgres` (brings `mc-agent-postgres-bundle`) | `mc-agent-starter-bundle` |
| Postgres without Spring ([guide](./persistence/index.md#what-the-class-path-must-contain)) | one `-pg` module per area, each bringing `mc-jdbc-plugin`: `mc-agent-session-pg`, `mc-agent-management-pg`, `mc-agent-management-skill-pg`, `mc-agent-plugin-llmtrace-pg`, `mc-agent-tools-todo-pg`, `mc-agent-tools-usermemory-pg`, `mc-agent-migration-pg`, and `mc-llm-management-pg`, `mc-workflow-persistence-pg` for LLM configurations and workflows; plus the driver `org.postgresql:postgresql` (`<scope>runtime</scope>`) | `mc-agent-bundle` or `mc-agent-management-bundle` |
| More for a Spring Boot server | `mc-agent-starter-namespace`, `mc-agent-starter-registry`, `mc-agent-starter-extension`, `mc-agent-starter-virtual-env` | `mc-agent-starter-bundle` |

Which jar holds what, level by level, is on [Modules](./modules.md).
