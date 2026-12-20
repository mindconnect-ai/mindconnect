---
title: Skills
---

# Skills

Demo: `SkillDemo` in `agents/demo/mc-agent-session-demo`.

Needs: [`mc-agent-bundle`](./dependencies.md#the-bundles).

A **skill** is a piece of know-how written down once and loaded when it is
needed: how a report is formatted here, what a release involves, the checklist
a customer reply has to satisfy.

The point is what a skill costs. Only its **name** and **description** stand in
the system prompt — one line each. The instructions arrive when the model calls
the `skill` tool for that name, and only for the skill it asked about. Ten
skills therefore cost ten lines until one is used, which is what makes it worth
writing them out at length instead of squeezing them into a system prompt.

```text
System prompt                          skill("weekly-report")
─────────────────────────              ─────────────────────────
## Skills                              # Skill: weekly-report
- weekly-report: Use when writing …    Use when writing the weekly report
- release: Use when cutting a release  Source: the project in the working directory
- house-style: Use when writing for …  Directory: /repo/.mindconnect/skills/weekly-report

                                       ## Weekly report
                                       1. Read last week's report under reports/.
                                       2. …
```

## Where skills come from

Three sources, all read fresh on every round — an edited skill is in effect on
the next turn, no restart:

| Source | Where | Who edits it |
|--------|-------|--------------|
| **Managed** | stored by this installation | the **Skills** screen in the admin UI, `/api/skills`, or an import from a [registry](./registry.md) |
| **User** | `~/.mindconnect/skills/` (see below) | the user, in their own files |
| **Project** | `.mindconnect/skills/` in the session's working directory | whoever commits to that repository |

Two skills of the same name are one skill: the more specific source wins,
**project over user over managed**. A project that disagrees with the
installation about how its reports are written is right about its own reports.

## Writing one

A skill is a `SKILL.md` — front matter for the fields, the body for the
instructions. Either layout works:

```text
.mindconnect/skills/weekly-report/SKILL.md   ← a directory, and the files it needs beside it
.mindconnect/skills/release.md               ← a single file, for a skill that needs nothing else
```

```markdown
---
name: weekly-report
description: Use when writing the weekly status report for a customer
tools: file_read, vector_search
---
## Weekly report

1. Read last week's report under `reports/`.
2. Start from `template.md` in this skill's directory.
3. …
```

| Field | Meaning |
|-------|---------|
| `name` | what the model passes to the `skill` tool — lower-case letters, digits and dashes. Defaults to the directory (or file) name. |
| `description` | **the one line the model decides on.** Say *when* to reach for the skill, not what the instructions contain. |
| `tools` | optional (`allowed-tools` is read too); the tools the instructions expect. Named to the model when the skill is loaded — this **grants nothing**, the agent's own bindings still decide what it may call. |

The body is Markdown, handed over whole (cut at 50 000 characters). A skill in
its own directory is handed over with that directory's path, so files beside
the `SKILL.md` — a template, a checklist, a script — are one `file_read` away.

## Giving an agent skills

In the admin UI, open the agent's edit form. **Skills** is one of three:

- **All skills** (the default): every skill the installation, the user and
  the project have — a skill added later is then in reach without touching
  the agent.
- **Specific skills**: only the ones you tick in the list that appears
  below. None ticked is none.
- **None**: the agent has neither the `skill` tool nor a word about skills in
  its prompt.

Through the REST API, the same setting is `definition.metadata.skills` on the
agent, a list of names: no key is all skills, `[]` is none
(see [Agent definition JSON](./agent-json.md#definitionmetadata)).

In an agent file of the flat form it is one field — `mode` is
`ALL`, `SPECIFIC` or `NONE`, and `names` counts for `SPECIFIC` only:

```json
{ "skills": { "mode": "SPECIFIC", "names": ["weekly-report", "release"] } }
```

A file without the field has all skills. The earlier shape,
`{ "enabled": true, "names": [] }`, is still read: on with names is
`SPECIFIC`, on without names is `ALL`, off is `NONE`.

Sub-agents are agents: a specialist gets its own skills the same way, and a
skill loaded by one is not in any other's context.

## The `skill` tool

The tool is injected, not assigned: an agent whose skills are not `NONE` has
it, one set to `NONE` does not, and you do not add it to the tool list by hand. It takes
one parameter, `name`, whose allowed values are exactly the skills that agent
may load — so a model cannot invent one, and a wrong guess costs no round.

In the admin UI's chat a person can ask for a skill by name: a message that
begins with `/<skill>` is sent with a line that tells the agent to load that
skill first ([Agents](admin-ui/agents.md)). Only the skills the chat's agent
may load are taken that way.

## Managing skills

The **Skills** screen lists every stored skill — one switched off included,
marked `(off)` — plus the files in the signed-in user's own skills directory.
Stored skills are created, edited, switched off and deleted there; a skill read
from a file is shown read-only and edited where it lies. A stored name is
unique: saving a second skill under a name one already has is refused, since
an agent looks skills up by name. Every stored skill can be fetched as
a `SKILL.md` (`/api/skills/{id}/markdown`)
— drop that file into a repository's `.mindconnect/skills/` and it travels with
the code.

`/api/skills` does what the screen does, with the same rules: it lists the
stored skills the caller may read, then the caller's own files (`source`
`user`, the name as id), which it reads and never changes (`409`, code `read_only`).
A skill is read, created and changed in one shape, the runtime's `Skill`:
`{id, name, description, group, instructions, tools, enabled, source,
directory, createdAt, updatedAt, version}`. `POST` takes it whole — `group` is
`general`, `enabled` `true` and `tools` empty unless it says otherwise; `PATCH`
takes a [merge patch](./rest-api.md#changing-by-merge-patch) of it — `null`
clears the description, puts the skill back into the `general` group or empties
the tools, and `version` is the one the change was made from. `id`, `source`,
`directory` and the times are the server's and ignored. A skill without a name
or instructions, and a field a skill does not have, are refused (`400`, code `invalid`).
Creating, changing and deleting a skill is for those who may manage it — by
the default rules the namespace's managers.

Skills shipped with the app are installed from `initial-data/skills/*.md`
into every namespace, the first time the namespace is used, when no stored
skill carries their name; see [Initial data](./initial-data.md). A stored skill
is never overwritten by the shipped version — it is prose someone has since
made their own. A shipped skill that was deleted stays deleted: the namespace
remembers that it had it. **Install → Initial data updates** lists it as NEW and brings
it back.

A skill can also come from a [registry](./registry.md): an entry of type
`skill` points at a `SKILL.md` in a GitHub repository, and *Import* on the
registry screen stores it as a managed skill. The public
[mc-registry](https://github.com/mindconnect-ai/mc-registry) carries a few —
writing Word and PowerPoint files through `code_execute`, reading the
Deutsche Bahn and Swiss public-transport APIs through `bash` — as examples of
the shape.

## Configuration

| Property | Environment | Default | Notes |
|----------|-------------|---------|-------|
| `mindconnect.agent.skills.user-dir` | — | `~/.mindconnect/skills` | Where a user's own skills live. Right for a desktop; a server runs as one service account, so put `{user}` in the value (e.g. `/srv/mindconnect/users/{user}/skills`) and each user gets a directory of their own. `off` drops the user scope, leaving the stored skills and the project's. |

Project skills need no configuration: they are read from
`.mindconnect/skills/` in whatever working directory the chat is pointed at,
like a project's [`AGENTS.md`](./prompt-renderer.md).

## Embedding without Spring

`SkillDemo` gives the builder one skill from a directory of `SKILL.md` files and one written in code;
to the agent they are the same:

```java
try (SessionRuntime runtime = new SessionRuntimeBuilder()
    .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
        .withApiKey(System.getenv("OPENAI_API_KEY")))
    // One from a file, one in code: to the agent they are the same.
    .skillDirectory(skills)
    .skill(SkillDefinition.of("release-notes", "How we write release notes for customers.",
        "Group the changes under Added, Changed and Fixed, one line each, in plain words."))
    .build();
```

A skill handed to the builder is one every agent may load, unless the agent's
metadata names its skills (`skills`, a list of names). Skills from the
user's directory and the project come with `SkillFilePlugin`
(`mc-agent-session-directory`); `SkillSourcePlugin` (`mc-agent-management`)
adds the stored ones below them, on top of a store plugin — see
[Architecture](./architecture.md#what-an-installation-adds).

## Skills, tools and sub-agents

They answer different questions, and they compose:

- A **tool** is something the agent can *do*. A skill cannot add one.
- A **skill** is how something is *done here* — text, loaded on demand.
- A **sub-agent** is a separate context doing a piece of work and reporting
  back.

A skill that says "use `run_agent` with the `verifier` agent, then check its
answer against the list below" is all three working together.
