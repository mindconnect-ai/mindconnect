# 0011: A permission rule may name a pattern over the call's arguments, decided at the call

Status: accepted · 2026-12-19

## Context
A rule covers a tool by name (`*` matches any characters), so `bash` is allowed
whole or not at all. A coding harness wants `bash(git status*)` or
`file_edit(src/**)`. What a pattern meets differs per tool, and a shell line
can chain commands, so a naive match lets `git status; rm -rf ~` through.

## Decision
`PermissionRule` gets a third component, the argument pattern (empty for none);
`settings.json` writes it as `"bash(git status*)"`. A tool names what a pattern
meets through a new default method on `Tool`, `permissionSubjects(arguments)`:
`bash` the simple commands of its line, the file tools the normalised path,
`web_fetch` the host. Without subjects a tool fails closed: an `allow` with a
pattern never covers its call, an `ask` or `deny` with a pattern always does.
`bash` gives no subjects for a line with `$(…)`, backticks, `<(…)` or a
construct it does not split.

A rule with a pattern counts only when a call is made, never when tools are
offered: `deny("bash", "rm *")` leaves `bash` on offer. At the call, an `allow`
covers when every subject matches, an `ask` or `deny` when any does; the
effects then go through the one table of `ToolPermission`, unchanged. In a
pattern `*` matches any characters, except in a path, where `*` stops at `/`
and `**` does not. A relative path pattern counts from the working directory.

## Consequences
The record's constructor takes three arguments; callers of `new
PermissionRule(name, effect)` pass `""`. `ToolPermission.decide` and the
session's `TOOL_CALL` hook receive the call's subjects. "Allow for this
session" still remembers the tool; remembering a pattern comes after this.
