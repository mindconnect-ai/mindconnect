package ai.mindconnect.agent.loop.domain;

/**
 * Where an agent came from. Set by the place that supplies the agent — the store, a directory of agent
 * files — never by whoever calls it, so what it decides cannot be claimed: a stored agent may run on its
 * own model for whoever may use it, while an agent defined by its caller asks for the model too.
 */
public enum AgentSource {

    /** Stored by this installation: created in the admin UI or through the API, in the namespace's store. */
    MANAGED,

    /** A file under the user's own agents directory; theirs in every project. */
    USER,

    /** A file under the session's working directory — the project's own. */
    PROJECT,

    /** Defined in code or by its caller — a workflow step's inline agent, say — and stored nowhere. */
    INLINE
}
