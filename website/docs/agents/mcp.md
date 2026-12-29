---
title: MCP servers
description: Give an agent the tools of Model Context Protocol servers — named in code, registered once in an installation and switched on per user, or registered in the Admin UI — and serve our own tools to an MCP client.
---

# MCP servers

Demos: `McpAgentLoopDemo`, `RemoteMcpAgentLoopDemo` and `UserMcpDemo` in
`agents/demo/mc-agent-mcp-demo`.

Needs: [`mc-agent-bundle`](./dependencies.md#the-bundles) and [`mc-agent-mcp-bundle`](./dependencies.md#the-bundles).

The tools of a [Model Context Protocol](https://modelcontextprotocol.io) server are tools of the
runtime, named `<prefix>_<tool>`: a server with the prefix `fs` turns its `read_text_file` into
`fs_read_text_file`. Every MCP tool asks before it runs unless a rule allows it
([Approvals and questions](./approvals.md#which-calls-ask)). The MCP client is `mc-agent-tools-mcp`;
an installation takes `mc-agent-mcp-bundle` ([Modules](./modules.md)).

## A server named in code

On the loop and in `SessionRuntimeBuilder`, `mcpServer(McpServer…)` names the servers. A local
server runs as a process and talks over stdio (`McpAgentLoopDemo`):

```java
try (AgentLoop loop = new AgentLoopBuilder()
        .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                .withApiKey(System.getenv("OPENAI_API_KEY")))
        .instructions("You work in the directory " + workspace + ". Use absolute paths with the tools, "
                + "then answer in one sentence.")
        .mcpServer(McpServer.process("fs", "npx", "-y", "@modelcontextprotocol/server-filesystem",
                workspace.toString()))
        // An MCP tool asks before it runs; this program allows the two its task needs.
        .permissionRule(PermissionRule.allow("fs_read_text_file"), PermissionRule.allow("fs_write_file"))
        .build()) {
```

A remote server is reached over streamable HTTP (`RemoteMcpAgentLoopDemo`):

```java
try (AgentLoop loop = new AgentLoopBuilder()
        .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                .withApiKey(System.getenv("OPENAI_API_KEY")))
        .instructions("Use the DeepWiki tools, then answer in two sentences.")
        .mcpServer(McpServer.http("deepwiki", "https://mcp.deepwiki.com/mcp"))
        // An MCP tool asks before it runs; DeepWiki's only read, and this program allows them.
        .permissionRule(PermissionRule.allow("deepwiki_read_wiki_structure"),
                PermissionRule.allow("deepwiki_read_wiki_contents"), PermissionRule.allow("deepwiki_ask_wiki_question"))
        .build()) {
```

Without a builder method, a server is named with
`McpToolResolver.of(McpServer.process("fs", "npx", "-y", "@modelcontextprotocol/server-filesystem", dir))`
(or `McpServer.http(id, url)`), combined with other tools by `ToolResolver.combined(…)` into one
resolver that closes them all.

### With the directory builder

**MCP servers** come in through `toolResolver(…)`: add `mc-agent-tools-mcp` and hand over the
resolver `mcpServer(…)` would have made. The runtime closes it, and with it the connections; an
agent is offered the server's tools its definition names, and each asks first unless a rule allows it:

```java
try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder()
        .model(config)
        .toolResolver(McpToolResolver.of(
                McpServer.process("fs", "npx", "-y", "@modelcontextprotocol/server-filesystem", project.toString()),
                McpServer.http("docs", "https://mcp.example.com/mcp").withHeader("Authorization", "Bearer " + token)))
        .permissionRule(PermissionRule.allow("fs_read_text_file"))
        .build()) {
    …
}
```

`DirectoryBuilderMcpTest` in `agents/demo/mc-agent-mcp-demo` runs this with a stdio server of its own
and a scripted model.

## Registered once, switched on per user

`McpGatewayPlugin` (`mc-mcp-gateway`) provides the in-process `McpGateway` and its
`McpRegistryAdmin`; the tool registry's MCP provider finds the gateway, so every registered
server's tools are tools of the runtime, named `<prefix>_<tool>`. Registrations are kept in
memory unless `FileMcpStorePlugin` keeps them under `data.base-dir`
(`<data>/<namespace>/system/mcp-servers`, as a server does). Process and docker targets start
only where the program allows them: `McpGatewayPlugin.ALLOW_PROCESS` and `ALLOW_DOCKER`
(stored keys `mcp.allow-process`, `mcp.allow-docker`), off by default. With `UserPlugin`
installed, a user's row `group:mcp/<server>` in `UserToolService` adds that server's tools to the
user's sessions without the agent naming them, and switching the row off takes them out again.
A user adds only tools the program lets users add (`UserToolPolicy`; by default the namespace's tool
settings, else tools that only read), so the demo allows every one.
The row names that server's tools whether one server is registered or several, and a server
saved after the runtime is built is a tool of it from the next lookup on.
`UserMcpDemo` puts that installation together on the session builder, with a small MCP server of its
own:

```java
return new SessionRuntimeBuilder()
        .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                .withApiKey(System.getenv("OPENAI_API_KEY")))
        // Kept to hand: the demo asks its hooks what a turn would offer the model.
        .registry(registry)
        // The tools of the installation, the MCP servers' among them, and what each user adds to them.
        .plugin(new ToolRegistryPlugin())
        .plugin(new UserPlugin())
        // Users add only the tools the program lets them; here every one, the MCP server's included.
        .plugin(Plugin.of("users-add-any-tool", installed -> installed.provide(UserToolPolicy.class, () -> toolName -> true)))
        .plugin(new FileUserPlugin())
        .plugin(new McpGatewayPlugin())
        .plugin(new FileMcpStorePlugin())
        .setting(InstallationSetting.DATA_DIRECTORY, dataDirectory)
        // The users' own variables and the configs' credentials are stored encrypted with it.
        .setting(LlmConfigPlugin.ENCRYPTION_KEY, encryptionKey)
        .setting(McpGatewayPlugin.ALLOW_PROCESS, true)
        // An MCP tool asks before it runs; the order server only reads, and this program allows it.
        .permissionRule(PermissionRule.allow("orders_order_status"))
        .without(SessionTitleGeneratorPlugin.class)
        .build();
```

It registers the server and switches it on for ada:

```java
mcpRegistryAdmin.save(McpServer.process("orders", orderServer).registration());
System.out.println("1. Registered " + mcpRegistryAdmin.all().stream().map(server -> server.id().value()).toList()
        + " under " + dataDirectory);

UserTool ordersForAda = userToolService.create(ada, NewUserTool.of("group:mcp/orders"));
```

## In Spring

In a Spring Boot application the gateway comes with `mc-agent-starter-mcp`, which
[`mc-agent-starter-bundle`](./dependencies.md#the-spring-boot-starters) brings together with the MCP
client `mc-agent-tools-mcp`. The starter makes the in-process `McpGateway` and its `McpRegistryAdmin`
beans and lists both as services of the runtime (`McpGatewayRuntimeServiceAutoConfiguration`): a bean
injects them, and the runtime's tools and plugins ask the registry, `registry.get(McpRegistryAdmin.class)`.

| Property | Default | What it decides |
|----------|---------|-----------------|
| `mindconnect.mcp.enabled` | `true` | Whether the starter sets up the gateway |
| `mindconnect.mcp.allow-process`, `mindconnect.mcp.allow-docker` | `false`, with sign-in or without | Whether `process` and `docker` targets start |
| `mindconnect.mcp.container-runtime` | `auto` | The container runtime `docker` targets start with |
| `mindconnect.mcp.catalog.enabled` | `false` | Suggestions from Docker's MCP catalog; with it `catalog.url` (empty: Docker's catalog), `catalog.ttl` (`PT6H`) and `catalog.timeout` (`PT10S`) |

- **The store** is files under `mindconnect.data.base-dir`. A `McpStoreFactory` bean of the application
  takes its place: it makes the `McpServerRepository` and the `McpDiscoveryStore`. With
  `mc-agent-starter-postgres` and `mindconnect.persistence.kind=postgres` that starter has one.
- **The gateway** is replaced with a `McpGateway` bean of the application; the starter's backs off.
- **Encryption.** With `mindconnect.encryption.secret-key` set, the values of `env` and `headers` are
  stored encrypted, the names in plain. The starter takes the runtime's key; the application declares
  no bean for it. Values stored in plain before the key was set are encrypted at the next start.

Every setting: [Environment variables](./environment-variables.md#runtime-configuration-spring-properties).

## Registered in the Admin UI

Tools from [Model Context Protocol](https://modelcontextprotocol.io) servers are
**registered, not compiled in**. Open **MCP Servers** in the admin UI, register a
server, and its tools join the catalog as `<prefix>_<tool>` — a server registered
with prefix `gmail` turns its `search_emails` into `gmail_search_emails`.

| Target | Runs the server as |
|--------|--------------------|
| `docker` | a container image, talking over stdio |
| `process` | a local command such as `npx -y …`, talking over stdio |
| `http` | a remote endpoint over streamable HTTP — https unless it is on localhost |

- **Try before you save.** *Test connection* starts the server once and lists its tools.
- **Who may use it.** The row's **Access** button restricts a server's tools to groups and
  people of the namespace — see [Groups and grants](permissions.md#groups-and-grants).
- **Suggestions.** With `MC_MCP_CATALOG_ENABLED=true` the screen searches Docker's MCP
  catalog and prefills a registration; required secrets arrive as `${NAME}`
  placeholders to replace with the value.
- **Values are used as entered.** A value in `env` or `headers` — an API key, say —
  is stored in the registration and sent as it is; with an encryption key
  (`MINDCONNECT_ENCRYPTION_SECRET_KEY`) the values are stored encrypted, the names
  in plain. `${NAME}` is reserved for
  variables of the signed-in user; until users can set them, a registration that
  uses one does not start. The environment of the server process is never read.
- **Starting a server here is the installation's decision.** `process` and `docker`
  targets run with the rights of the admin UI, and registering asks for a login, not an
  admin role. They start only where `mindconnect.mcp.allow-process` /
  `mindconnect.mcp.allow-docker` allow it (`MINDCONNECT_MCP_ALLOW_PROCESS`,
  `MINDCONNECT_MCP_ALLOW_DOCKER`); unset, both are off, with sign-in or without —
  the same settings and default as `McpGatewayPlugin`'s. `http` needs neither. A
  started server inherits only `PATH`, `HOME`, locale, proxy and container-daemon
  variables; anything else it needs goes into its registration's `env`.
- **How long a connection lives.** In a chat a server's connection belongs to the
  session: the turns of the session reuse it, deleting the session closes it (with
  the sessions under it), and one left unused (30 minutes by default) is closed anyway; in a bare agent loop, whose tools are made for nobody in particular, it
  lasts as long as the loop's tool resolver and closing the resolver ends it. A workflow
  started for a user outside any chat still gets no MCP call.
- **The prefix is fixed** once a server is registered: agents bind the tool names it
  produces. Register a new server to use a different one.
- **Storage:** one JSON file per server under
  `<data.base-dir>/<namespace>/system/mcp-servers/`, the discovered tools cached beside it.
  With `mindconnect.persistence.kind=postgres` the same documents are rows of `mc_mcp_server`
  and `mc_mcp_schema_cache`, per namespace; a namespace's files are imported once, the
  first time it is used, and left where they are.

Gmail ships as a bundled, **disabled** registration running
`@gongrzhe/server-gmail-autoauth-mcp` via `npx`. Run
`npx @gongrzhe/server-gmail-autoauth-mcp auth` once, then enable it in the admin UI.


## Our own tools, served over MCP

The other direction: an **MCP export** offers tools of this installation to an MCP client — a coding
assistant, another agent framework. An export is an `McpExportDefinition` (`mc-mcp-export-api`): a name,
the tools as an agent would bind them, and a workspace. In the Admin UI it is made under
**Settings → Tools → MCP Exports**: a name, the tools ticked from the installation's, the workspace.
In code it is saved through `McpExportAdmin`:

```java
registry.get(McpExportAdmin.class).save(new McpExportDefinition("office", "Office tools.",
        List.of(ToolBinding.of("web_search"), ToolBinding.of("file_read")), McpExportWorkspace.PER_USER));
```

With `mc-mcp-export-rest` on the classpath (the Admin UI app and the API app bring it; in the
[Quarkus](./quarkus.md) application `mc-agent-quarkus-mcp-export`) the export is
served at `POST /api/mcp/office`, in a namespace at `/ns/{namespace}/api/mcp/office`, over streamable
HTTP. A client signs in like every caller of the REST API, with a bearer token.

- **No session.** Every call stands alone. The same user works in the same directory at every call;
  what a tool holds in memory for a call, such as a started container, is let go when the call ends.
- **Workspace.** `NONE`, `PER_USER` (a directory of the caller's own) or `SHARED`, below the
  namespace's area in `mcp-exports/<export>`. A tool that can be rooted in a directory (the file
  and document tools, `bash`, `code_execute`: the ones with a `baseDir` or `mountDir` override) is
  not saved into an export with `NONE` and not served by one. Deleting an export removes its
  workspaces.
- **`bash` in the foreground.** A command an export runs is never started in the background: the
  parameter is fixed and not offered to the client.
- **The server never asks.** What an export lists runs. A tool a [permission rule](./approvals.md)
  denies or makes ask is not listed, and a tool that asks back fails. The rules are the user's and
  the installation's: a settings file in the workspace is no project's and is not read. Each tool
  says whether it only reads (`readOnlyHint`), which a client asks its own user by. So whoever puts
  a tool into an export
  allows it for every client of the export's users.
- **Who may.** Every user of the namespace may use an export, and who manages the namespace makes,
  changes and deletes it (`AccessResource.McpExport`; a grant cannot name one yet). A caller is listed
  and may call the tools they may [use](./permissions.md); guards at
  `ToolHook.CALL` ([hook points](./hook-points.md#the-points-of-every-tool-call)) hold as in a turn,
  hooks at `SessionHook.TOOL_CALL` do not run.

The store `mcp-exports` follows the installation's [persistence](./persistence/index.md): on files an
export is `<data>/<namespace>/system/mcp-exports/<name>.json`, in Postgres a row of `mc_mcp_export`
(`mc-mcp-export-pg`, part of the Postgres bundle), in memory it is gone with the process. Tools
only — agents and the tools plugins add to a turn (`ask_user`, `run_agent`) are not part of an export.
The endpoint answers the revisions 2025-03-26 to 2025-11-25 of the protocol with tools alone: no
resources, no prompts, no stream.
