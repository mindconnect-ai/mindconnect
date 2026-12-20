# mc-agent-settings-demo

**Operator user:** A Java developer who decides where an installation keeps its data — in memory, on
files or in Postgres — and wants to choose it by settings, not by code.

Typed settings pick the stores: the same `SessionRuntime` and `ManagementRuntime` in memory, on files and
in Postgres, the traces alone in a database of their own, and agents and skills from the database, the
home and the project. Every store of every kind is on the class path; each looks at the
`PersistenceSetting` and only the one it names provides. Each demo is a test with a scripted model: no
model call, no key.

| Test | What it shows |
|------|---------------|
| [`SessionPersistenceDemoTest`](src/test/java/ai/mindconnect/demo/settings/SessionPersistenceDemoTest.java) | one `SessionRuntimeBuilder` program, its sessions in memory, on files or in Postgres by a `PersistenceSetting` alone (Postgres reached through a `DataSourceSetting`); the runtime is built again and the session looked for |
| [`ManagementPersistenceDemoTest`](src/test/java/ai/mindconnect/demo/settings/ManagementPersistenceDemoTest.java) | the same for a whole installation on `ManagementRuntimeBuilder`: one setting moves sessions, messages, stored agents and skills, traces, todo lists, user memories and the migration log |
| [`MixedPersistenceDemoTest`](src/test/java/ai/mindconnect/demo/settings/MixedPersistenceDemoTest.java) | the LLM traces alone in a database of their own, everything else in memory: a named setting (`setting("llm-traces", ...)`) is read before the unnamed one |
| [`AgentAndSkillSourcesDemoTest`](src/test/java/ai/mindconnect/demo/settings/AgentAndSkillSourcesDemoTest.java) | agents and skills from the database (or files), the user's home and the project at once, and who wins a name |

Each setting and its properties: [Persistence](../../../website/docs/agents/persistence/index.md).
Which demo answers which question: [the demo index](../README.md).

## Run

From the repository root:

```bash
mvn -q -f agents/demo/mc-agent-settings-demo/pom.xml test
```

The Postgres parts run against `MC_JDBC_TEST_URL`, `MC_JDBC_TEST_USER` and `MC_JDBC_TEST_PASSWORD` (by
default `jdbc:postgresql://localhost:5433/postgres`), each in a fresh schema, and are skipped where no
database answers:

```bash
podman run -d -p 5433:5432 -e POSTGRES_PASSWORD=test pgvector/pgvector:pg17-trixie
```
