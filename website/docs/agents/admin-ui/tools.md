---
title: Tools
sidebar_position: 3
---

# Tools

The **Tools** section is the catalogue of tools that agents can be given. Here
you can:

- **Browse** the available tools — grouped by their `group()` rubric with a
  search box — and read their descriptions.
- **Inspect** a tool's input schema (the parameters it accepts) and its
  **config overrides** schema (the keys an agent binding may set in
  `overrides`).
- **Test** a tool by running it with sample input and seeing the result.

- Change a tool's **Settings**: switch it off for every agent, let users add
  it to their own chats (**Users may add**), or replace what it and its
  parameters tell the model.

**Users may add** decides which tools anybody in the namespace can add on the
[My tools](./index.md#my-tools) tab, whatever the agents list. By default only
tools that read: `get_current_datetime`, `web_search`, `web_read`, `file_read`,
`file_list`, `glob`, `grep`, the document readers (`read_document`,
`read_document_section`, `document_outline`, `document_sections`,
`document_file_read`, `grep_document`), `vector_search`, `mail_folders`,
`mail_list`, `mail_read`, `calendar_calendars`, `calendar_events` and
`calendar_read`. A tool that writes, sends, deletes or runs code — `vector_upsert`
too, which would change what everybody's searches find — is an admin's to allow.

On a server (the `server` profile) a binding's `baseDir`, and the directory
`code_execute` mounts, must lie inside the namespace's own
`<data.base-dir>/<namespace>/`; the form refuses anything else. **Test** runs in
`<data.base-dir>/<namespace>/tools`.

The catalogue itself comes from the code on the classpath.

Tools are assigned to agents in the [Agents](./agents.md) section — open an
agent's detail view and add the tools it's allowed to call (e.g. `web_search`,
`file_read`, `run_agent`).

Tools range from filesystem (`file_read`, `glob`, `bash`), documents
(`read_document`, `grep_document`), web (`web_search`, `web_read`,
`web_read_browser`), orchestration (`run_agent`, `run_agents`, `todo_write`),
to integrations like Gmail.

Want to add your own? See [Tools](../tools.md#a-tool-module)
for how to build and register a custom tool.
