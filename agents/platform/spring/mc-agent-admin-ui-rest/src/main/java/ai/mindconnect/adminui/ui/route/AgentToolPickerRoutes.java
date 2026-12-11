package ai.mindconnect.adminui.ui.route;

import ai.mindconnect.ui.model.UiTrigger;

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
        return UiTrigger.api("GET", AgentRoutes.API + "/" + segment(agentId) + "/tools/picker");
    }
}
