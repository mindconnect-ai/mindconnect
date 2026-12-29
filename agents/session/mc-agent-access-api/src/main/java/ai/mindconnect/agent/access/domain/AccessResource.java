package ai.mindconnect.agent.access.domain;

import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;

/**
 * What a principal wants to act on, in the namespace the call works in. A resource that belongs to
 * somebody names its owner, so that a rule can tell one's own from another user's without a lookup.
 */
public sealed interface AccessResource {

    /** Whom the resource belongs to; empty for what the namespace shares. */
    default Optional<UserId> ownerIfAny() {
        return Optional.empty();
    }

    /**
     * A definition by the kind clients name it with — {@code agents}, {@code tools}, {@code mcp-servers},
     * {@code vector-stores}, {@code skills}, {@code llm-configs} or {@code workflows} — and its name.
     *
     * @throws IllegalArgumentException for any other kind
     */
    static AccessResource ofKind(String kind, String name) {
        return switch (kind) {
            case "agents" -> Agent.of(name);
            case "tools" -> Tool.of(name);
            case "mcp-servers" -> McpServer.of(name);
            case "vector-stores" -> VectorStore.of(name);
            case "skills" -> Skill.of(name);
            case "llm-configs" -> LlmConfig.of(name);
            case "workflows" -> Workflow.of(name);
            default -> throw new IllegalArgumentException("No kind of definition '" + kind
                    + "': agents, tools, mcp-servers, vector-stores, skills, llm-configs or workflows");
        };
    }

    /**
     * Sessions: one ({@link #of}), the sessions of one user ({@link #ofOwner}) — one to be opened for
     * them, or theirs to be heard — or the sessions of every user of the namespace ({@link #any}).
     *
     * @param id    the session; {@code null} for more than one
     * @param owner the user the session belongs to; {@code null} for every user's
     */
    record Session(SessionId id, UserId owner) implements AccessResource {

        public static Session of(SessionId id, UserId owner) {
            if (id == null) throw new IllegalArgumentException("id must not be null");
            return new Session(id, owner);
        }

        /** The sessions of {@code owner}: one to be opened for them, or all of theirs. */
        public static Session ofOwner(UserId owner) {
            if (owner == null) throw new IllegalArgumentException("owner must not be null");
            return new Session(null, owner);
        }

        /** The sessions of every user of the namespace. */
        public static Session any() {
            return new Session(null, null);
        }

        public Session withOwner(UserId owner) {
            return new Session(id, owner);
        }

        public Optional<SessionId> idIfAny() {
            return Optional.ofNullable(id);
        }

        @Override
        public Optional<UserId> ownerIfAny() {
            return Optional.ofNullable(owner);
        }
    }

    /** A stored agent of the namespace; one with an owner is that user's own. */
    record Agent(String name, UserId owner) implements AccessResource {

        public static Agent of(String name) {
            return new Agent(name, null);
        }

        public Agent withOwner(UserId owner) {
            return new Agent(name, owner);
        }

        @Override
        public Optional<UserId> ownerIfAny() {
            return Optional.ofNullable(owner);
        }
    }

    /** A tool, by its name and the group it is offered in, such as the MCP server it comes from. */
    record Tool(String name, String group) implements AccessResource {

        public static Tool of(String name) {
            return new Tool(name, null);
        }

        public Tool withGroup(String group) {
            return new Tool(name, group);
        }

        public Optional<String> groupIfAny() {
            return Optional.ofNullable(group);
        }
    }

    /** An MCP server, by how it runs: a process or a container on the host, or a remote one; {@code null} where not known. */
    record McpServer(String name, Transport transport) implements AccessResource {

        /** How an MCP server runs: what runs on the host is the installation's business. */
        public enum Transport { PROCESS, DOCKER, REMOTE }

        public static McpServer of(String name, Transport transport) {
            if (transport == null) throw new IllegalArgumentException("transport must not be null");
            return new McpServer(name, transport);
        }

        /** The server by its name alone, where how it runs is not known, as for one of its tools. */
        public static McpServer of(String name) {
            return new McpServer(name, null);
        }

        public McpServer withTransport(Transport transport) {
            return of(name, transport);
        }

        public Optional<Transport> transportIfAny() {
            return Optional.ofNullable(transport);
        }

        /** Whether it runs on the host: as a process or a container. */
        public boolean runsOnHost() {
            return transport == Transport.PROCESS || transport == Transport.DOCKER;
        }
    }

    /**
     * A vector store, by its scope: the namespace's knowledge, an agent's, or a chat's upload store. One
     * with an owner answers to that user alone.
     */
    record VectorStore(String name, Scope scope, UserId owner) implements AccessResource {

        /** Whose knowledge a store holds, as the store's registration says. */
        public enum Scope { GLOBAL, AGENT, SESSION }

        /** A store the namespace shares. */
        public static VectorStore of(String name) {
            return new VectorStore(name, Scope.GLOBAL, null);
        }

        public VectorStore withScope(Scope scope) {
            return new VectorStore(name, scope, owner);
        }

        public VectorStore withOwner(UserId owner) {
            return new VectorStore(name, scope, owner);
        }

        @Override
        public Optional<UserId> ownerIfAny() {
            return Optional.ofNullable(owner);
        }
    }

    /** A skill, by its name. */
    record Skill(String name) implements AccessResource {

        public static Skill of(String name) {
            return new Skill(name);
        }
    }

    /**
     * Tools of the namespace served over MCP, by the name the endpoint is served under: to use it is to
     * connect a client to it, to manage it to decide which tools it offers.
     */
    record McpExport(String name) implements AccessResource {

        public static McpExport of(String name) {
            return new McpExport(name);
        }
    }

    /**
     * An LLM config, by the name a user picks it by — an alias's own name, not the config it points to. Asked
     * where a user chooses a model; the model of a stored agent's own definition and the system's calls are
     * not asked about.
     */
    record LlmConfig(String name) implements AccessResource {

        public static LlmConfig of(String name) {
            return new LlmConfig(name);
        }
    }

    /** A stored workflow, by its id: in a chat, the tool {@code workflow_<id>} that runs it. */
    record Workflow(String id) implements AccessResource {

        public static Workflow of(String id) {
            return new Workflow(id);
        }
    }

    /**
     * A namespace itself: its settings, its variables, its members; without an id, a namespace yet to be
     * created ({@link #toBeCreated}), which only the installation grants.
     */
    record Namespace(String id) implements AccessResource {

        public static Namespace of(String id) {
            if (id == null) throw new IllegalArgumentException("id must not be null");
            return new Namespace(id);
        }

        /** A namespace somebody wants to create: {@link AccessAction#MANAGE} on it is creating one. */
        public static Namespace toBeCreated() {
            return new Namespace(null);
        }

        public Optional<String> idIfAny() {
            return Optional.ofNullable(id);
        }
    }
}
