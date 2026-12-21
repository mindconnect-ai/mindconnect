# 0011: A permission rule may name a pattern over the call's arguments, decided at the call

Status: accepted · 2026-12-19

## Context
A rule covers a tool by name (`*` matches any characters), so `bash` is allowed
whole or not at all. A coding harness wants `bash(git status*)`. What a pattern
meets differs per tool, and a shell line chains commands and redirects output,
so a naive match lets `git status; rm -rf ~` or `echo x > ~/.bashrc` through.

## Decision
`PermissionRule` gets a third component, the argument pattern (empty for none);
`settings.json` writes it as `"bash(git status*)"`. A tool names what a pattern
meets through a new default method on `Tool`, `permissionSubjects(arguments)`,
empty by default. Without subjects a tool fails closed: an `allow` with a
pattern never covers its call, an `ask` or `deny` with a pattern always does.
`bash` comes first and gives the simple commands of its line, split at `;`,
`&&`, `||`, `|` and newlines; it gives none for a line with `$(…)`, backticks,
`<(…)`, `>(…)`, a redirection or anything it does not split.

A rule with a pattern counts only when a call is made, never when tools are
offered. At the call an `allow` covers when every subject matches, an `ask` or
`deny` when any does; the effects then go through the one table of
`ToolPermission`, unchanged. `*` in a pattern matches any characters.

A pattern is a convenience, not a sandbox: `npm run *` runs whatever the
project's scripts say, `git *` lets `git -c` run any command.

## Consequences
The record's constructor takes three arguments; callers of `new
PermissionRule(name, effect)` pass `""`. `ToolPermission.decide` and the
session's `TOOL_CALL` hook receive the call's subjects. Paths for the file tools
and hosts for `web_fetch` follow in their own changes, on the same method.
"Allow for this session" still remembers the tool.
