package ai.mindconnect.adminui.ui.route;

import ai.mindconnect.ui.model.UiTrigger;

import static ai.mindconnect.adminui.ui.route.RoutePath.query;
import static ai.mindconnect.adminui.ui.route.RoutePath.segment;

/**
 * The paths of an agent's tool picker, below {@link AgentRoutes#API}: the controller maps them, the screens
 * call them.
 */
public final class AgentToolPickerRoutes {

    public static final String PICKER = AgentRoutes.AGENT + "/tools/picker";
    public static final String GROUP = PICKER + "/group";

    private AgentToolPickerRoutes() {
    }

    public static UiTrigger toolPickerDialog(String agentId) {
        return UiTrigger.api("GET", picker(agentId));
    }

    /** Switches one tool of the agent to {@code state}: OFF, ON or SEARCH. */
    public static UiTrigger setTool(String agentId, String tool, String state) {
        return UiTrigger.api("POST", picker(agentId) + "?tool=" + query(tool) + "&state=" + query(state));
    }

    /** Switches the tools a group holds now to {@code state}: OFF, ON or SEARCH. */
    public static UiTrigger setToolGroup(String agentId, String group, String state) {
        return UiTrigger.api("POST", picker(agentId) + "/group?group=" + query(group) + "&state=" + query(state));
    }

    private static String picker(String agentId) {
        return AgentRoutes.API + "/" + segment(agentId) + "/tools/picker";
    }
}
