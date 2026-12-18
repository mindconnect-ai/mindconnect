package ai.mindconnect.agent.access.domain;

/**
 * What a principal wants to do with a resource. Few and fixed, so that a rule can say in one line what
 * it grants; what an operation is ({@code rename} is a {@link #WRITE}) is decided where it is enforced.
 */
public enum AccessAction {

    /** See it: a session with what was said in it, the definition of an agent, a tool or a store. */
    READ,

    /** Use it without changing it: chat with an agent, have a tool called, search a store, load a skill. */
    USE,

    /** Change it: submit, steer, cancel, resume, fork, rename, attach and detach, switch the agent. */
    WRITE,

    /** Throw it away. */
    DELETE,

    /** Shape what others use: create, change, delete and register agents, tools, stores, MCP servers, settings. */
    MANAGE
}
