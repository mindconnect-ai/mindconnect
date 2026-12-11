package ai.mindconnect.adminui.ui.route;

import ai.mindconnect.ui.model.UiTrigger;

import static ai.mindconnect.adminui.ui.route.RoutePath.segment;

/**
 * The paths of an agent's tools, below {@link AgentRoutes#API}: the controller maps them, the screens' actions
 * call them. {@link RoutePath#ROW_ID} for the tool of a table row.
 */
public final class AgentToolRoutes {

    public static final String TOOLS = AgentRoutes.AGENT + "/tools";
    public static final String NEW = TOOLS + "/new";
    public static final String NEW_BUNDLE = TOOLS + "/new-group";
    public static final String BUNDLE = TOOLS + "/bundle";
    public static final String TOOL = TOOLS + "/{toolId}";
    public static final String EDIT = TOOL + "/edit";
    public static final String TEST = TOOL + "/test";

    private AgentToolRoutes() {
    }

    public static UiTrigger newToolForm(String agentId) {
        return UiTrigger.api("GET", tools(agentId) + "/new");
    }

    public static UiTrigger newToolBundleForm(String agentId) {
        return UiTrigger.api("GET", tools(agentId) + "/new-group");
    }

    /** Adds the tools of the form {@code formId} by the set. */
    public static UiTrigger addToolBundle(String agentId, String formId) {
        return UiTrigger.api("POST", tools(agentId) + "/bundle", formId);
    }

    /** Adds the tool of the form {@code formId}. */
    public static UiTrigger addTool(String agentId, String formId) {
        return UiTrigger.api("POST", tools(agentId), formId);
    }

    public static UiTrigger viewTool(String agentId, String toolId) {
        return UiTrigger.api("GET", tool(agentId, toolId));
    }

    public static UiTrigger editToolForm(String agentId, String toolId) {
        return UiTrigger.api("GET", tool(agentId, toolId) + "/edit");
    }

    /** Saves the tool from the form {@code formId}. */
    public static UiTrigger updateTool(String agentId, String toolId, String formId) {
        return UiTrigger.api("PUT", tool(agentId, toolId), formId);
    }

    public static UiTrigger deleteTool(String agentId, String toolId) {
        return UiTrigger.api("DELETE", tool(agentId, toolId));
    }

    public static UiTrigger testToolDialog(String agentId, String toolId) {
        return UiTrigger.api("GET", tool(agentId, toolId) + "/test");
    }

    /** Runs the tool with the arguments of the form {@code formId}. */
    public static UiTrigger runToolTest(String agentId, String toolId, String formId) {
        return UiTrigger.api("POST", tool(agentId, toolId) + "/test", formId);
    }

    private static String tools(String agentId) {
        return AgentRoutes.API + "/" + segment(agentId) + "/tools";
    }

    private static String tool(String agentId, String toolId) {
        return tools(agentId) + "/" + segment(toolId);
    }
}
