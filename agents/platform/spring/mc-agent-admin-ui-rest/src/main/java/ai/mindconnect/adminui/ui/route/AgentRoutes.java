package ai.mindconnect.adminui.ui.route;

import ai.mindconnect.ui.model.UiTrigger;

import static ai.mindconnect.adminui.ui.route.RoutePath.segment;

/**
 * The paths of the agent screens: the controller maps them, the screens' actions call them. Ids in paths are
 * their plain values, encoded by {@link RoutePath}.
 */
public final class AgentRoutes {

    public static final String API = "/admin/api/agents";
    public static final String SEARCH = "/search";
    public static final String NEW = "/new";
    public static final String AGENT = "/{id}";
    public static final String EDIT = AGENT + "/edit";
    public static final String COPY = AGENT + "/copy";
    public static final String SESSION = AGENT + "/sessions/{sessionId}";
    public static final String SKILLS_FIELD = "/skills-field";

    private AgentRoutes() {
    }

    public static UiTrigger list() {
        return UiTrigger.api("GET", API);
    }

    /** The search of the list, with the form {@code formId} as the body. */
    public static UiTrigger search(String formId) {
        return UiTrigger.api("POST", API + SEARCH, formId);
    }

    public static UiTrigger newForm() {
        return UiTrigger.api("GET", API + NEW);
    }

    /** Saves a new agent from the form {@code formId}. */
    public static UiTrigger create(String formId) {
        return UiTrigger.api("POST", API, formId);
    }

    public static UiTrigger detail(String agentId) {
        return UiTrigger.api("GET", agent(agentId));
    }

    public static UiTrigger editForm(String agentId) {
        return UiTrigger.api("GET", agent(agentId) + "/edit");
    }

    /** Saves the agent from the form {@code formId}. */
    public static UiTrigger update(String agentId, String formId) {
        return UiTrigger.api("PUT", agent(agentId), formId);
    }

    public static UiTrigger copy(String agentId) {
        return UiTrigger.api("POST", agent(agentId) + "/copy");
    }

    public static UiTrigger delete(String agentId) {
        return UiTrigger.api("DELETE", agent(agentId));
    }

    /** Deletes a session of the agent; {@link RoutePath#ROW_ID} for the session of the table row. */
    public static UiTrigger deleteSession(String agentId, String sessionId) {
        return UiTrigger.api("DELETE", agent(agentId) + "/sessions/" + segment(sessionId));
    }

    /** Where the form's skills picker asks to be drawn again; {@code agentId} null for a new agent. */
    public static String skillsField(String agentId) {
        return API + SKILLS_FIELD + (agentId == null ? "" : "?id=" + agentId);
    }

    private static String agent(String agentId) {
        return API + "/" + segment(agentId);
    }
}
