# 0009: A session keeps the agent definition it began with

Status: accepted · 2026-12-02

## Context
A managed session either followed its stored agent, resolved anew for every
turn, or ran on "own settings", a copy. A change in the chat silently turned
the one into the other, an edit of the agent changed conversations already
under way, and nobody could tell which of the two a session was.

## Decision
Every managed session keeps the definition of its stored agent as it was when
the session was opened, and beside it the agent's id (`agentId`) and a digest
of that definition (`agentDigest`). What the chat changes — model, prompt,
tools, sub-agents — changes the session's copy only. The digest, not the
agent's version, marks the state: the version counts edits of group, icon and
status too and misses stores rewritten by hand. `SessionAgent` tells
`outdated()` (`AGENT_CHANGED`, `AGENT_DELETED`) by comparing the agent with
the digest, and `changedInSession()` by comparing the copy with it, so a
session's own changes never read as outdated. Continuing on the agent as it is
now is a fork taken up on it (`fork`, then `useAgent`), never an overwrite.

What is resolved by name at each turn stays live and is never frozen: whether
a tool exists and is switched on, permission rules, the LLM config behind the
model's name, skills' content, MCP servers.

## Consequences
A session stored as following its agent (`agent: ref`) takes the agent as it
is at its next turn or when it is read, without a migration. A migration that
rewrites stored definitions rewrites the digests with them, or the sessions
read as outdated and changed.
