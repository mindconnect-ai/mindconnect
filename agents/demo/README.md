# Demos

Each demo is one class with a `main`, readable in a minute, that uses only the shipped API. Its class
comment says what the reader learns and gives the command line that runs it; most make paid calls to
OpenAI (`OPENAI_API_KEY`). Which entry point fits which program is said in
[Choose your level](../../website/docs/agents/choose-your-level.md).

| Module | Entry point |
|--------|-------------|
| [`mc-agent-loop-demo`](mc-agent-loop-demo), [`mc-agent-loop-tools-demo`](mc-agent-loop-tools-demo) | `AgentLoopBuilder` |
| [`mc-agent-session-demo`](mc-agent-session-demo) | `SessionRuntimeBuilder` |
| [`mc-agent-directory-demo`](mc-agent-directory-demo) | `DirectorySessionRuntimeBuilder` |
| [`mc-agent-management-demo`](mc-agent-management-demo) | `ManagementRuntimeBuilder` |
| [`mc-agent-settings-demo`](mc-agent-settings-demo) | typed settings on both builders: where the stores keep what they keep |
| [`mc-agent-mcp-demo`](mc-agent-mcp-demo) | MCP servers, on the loop and in an installation |
| [`mc-agent-spring-demo`](mc-agent-spring-demo) | the Spring starter |
| [`mc-agent-voice-demo`](mc-agent-voice-demo) | the voice WebSocket of a running server, JDK only |
| [`mc-extension-demo`](mc-extension-demo) | an extension jar for the Admin UI |

## I embed agents in my application

- start with the shortest program: an agent with a tool in a session → `SessionDemo` (session)
- define tools as annotated methods → `SessionDemo` (session)
- give an agent the shipped tools: files, bash, web, ask the user, a skill and a sub-agent from directories → `ToolboxDemo` (session)
- let a person approve a tool call before it runs → `ApprovalDemo` (session)
- answer approvals of a sub-agent working in the background, and wait until the session is idle → `BackgroundApprovalDemo` (session)
- give an agent skills, from a `SKILL.md` file and in code → `SkillDemo` (session)
- let an agent hand tasks to sub-agents, from code and from an agent file → `SubAgentDemo` (session)
- run a sub-agent in the background while the lead goes on → `BackgroundSubAgentDemo` (session)
- let a lead agent plan and check the work of several sub-agents → `LeadAgentDemo` (session)
- stream the answer token by token, with its cost → `StreamingDemo` (session)
- ask a question about an image, sent inline beside the text → `ImageDemo` (session)
- let an agent answer from a document indexed in a vector store, with `vector_search` → `KnowledgeDemo` (management)
- queue a follow-up question while a turn runs → `FollowUpDemo` (session)
- steer a running turn → `SteeringDemo` (session)
- fork a session and list a user's sessions → `ForkDemo` (session)
- refuse rude input and add a disclaimer to answers → `GuardDemo` (session)
- change what the model reads, not what the session keeps → `ModelCallHookDemo` (session)
- keep personal data from the model with a plugin of my own → `RedactionDemo` with `RedactionPlugin` (session)
- refuse bash commands by pattern with a plugin at the tool hook → `BashGuardDemo` (session)
- keep sessions on files, and a turn that waits for an approval, across a restart → `RestartDemo` (session)
- keep sessions and messages in my own store → `OwnStorageDemo` (session)
- switch every store between memory, files and Postgres by settings alone → `SessionPersistenceDemoTest`, `ManagementPersistenceDemoTest` (settings)
- keep the traces alone in a database of their own → `MixedPersistenceDemoTest` (settings)
- agents and skills from the database, the home and the project, and who wins a name → `AgentAndSkillSourcesDemoTest` (settings)
- set plugin and tool settings in code or from a source, and list them → `SettingsDemo` (session)
- see what the session level adds to the loop → `LoopAndSessionDemo` (session)
- get a running agent in a Spring Boot application → `SpringBootDemo` (spring)
- give an agent the tools of a local or a remote MCP server → `McpAgentLoopDemo`, `RemoteMcpAgentLoopDemo` (mcp)

Under the hood — the bare loop, where the program keeps the conversation itself. These show what the
session level cannot: the loop's own API, `loop.run`/`loop.resume` with a `TurnJournal` the program
holds.

- an agent loop with one annotated tool, the shortest loop program → `ToolAgentLoopDemo` (loop)
- an approval on the loop, the turn resumed with the program's journal → `ApprovalAgentLoopDemo` (loop)
- a question to the user on the loop → `AskUserAgentLoopDemo` (loop)
- one tool under two names, each with a parameter fixed in advance, on the loop → `ToolBindingAgentLoopDemo` (loop)
- the shipped tools on a loop without an agent, picked with `only(...)` → `BuiltInToolsAgentLoopDemo` (loop-tools)

## I build a coding harness for my team

- a coding agent that reads the home's and the project's `AGENTS.md`, skills and agents → `ProjectDirectoryDemo` (directory)
- the company's harness: a company agent, an own tool, a skill, a rule and an audit plugin in one builder chain → `CompanyHarnessDemo` (directory)
- company rules a developer's `settings.json` cannot loosen → `CompanyPolicyDemo` (directory)
- several sessions of one user at once, heard by one listener → `ParallelSessionsDemo` (directory)
- refuse bash commands by pattern → `BashGuardDemo` (session)

## I operate a server or a platform

- several namespaces with agents of the same name → `NamespaceDemo` (management)
- a tool switched on for one user alone → `UserToolDemo` (management)
- who may read, ask in and delete a user's session: users, the namespace's admin and a group of the program's plugin → `AccessDemo` (management)
- an agent restricted to one group by stored groups and grants, no code of the admin's own → `GrantsDemo` (management)
- tools offered to one group alone by a rule of the program's plugin, a call outside it answered in the tool's place → `ToolAccessDemo` (management)
- an MCP server registered once and switched on per user → `UserMcpDemo` (mcp)
- talk with an agent of a running server: microphone and speaker on the voice WebSocket → `VoiceDemo` (voice)
- a session that keeps its stored agent as it began, and a fork that takes up the edited one → `StoredAgentDemo` (management)
- stored agents as each other's sub-agents → `ManagedSubAgentDemo` (management)
- a user's sessions with what each waits for, answered by session → `SessionStatusDemo` (management)
- a user's sessions listed, one renamed, its agent changed mid-conversation, messages deleted and a question asked again → `SessionEditingDemo` (management)
- one tool under two names, each with a parameter fixed in advance, one with a description of its own and one with a parameter made required → `ToolBindingDemo` (management)
- an extension jar that brings a tool, an agent and a page to the Admin UI → `mc-extension-demo`

## Skills and agents from files: three places

`SkillDemo` and `SubAgentDemo` give the builder a directory of their own (`skillDirectory`,
`agentDirectory`) — for a program that ships its skills and agents as files. `ToolboxDemo` does the
same from its resources. `ProjectDirectoryDemo` lets `DirectorySessionRuntimeBuilder` find them where a coding agent
looks: the user's home and the project's `.mindconnect/`.
