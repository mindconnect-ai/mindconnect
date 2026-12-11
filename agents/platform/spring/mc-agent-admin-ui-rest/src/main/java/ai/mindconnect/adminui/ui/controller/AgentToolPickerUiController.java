package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.route.AgentRoutes;
import ai.mindconnect.adminui.ui.route.AgentToolPickerRoutes;
import ai.mindconnect.adminui.ui.service.AgentToolPickerUiService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agentrest.auth.CurrentUser;
import ai.mindconnect.chatui.ui.component.ToolPickerComponent.ToolState;
import ai.mindconnect.ui.model.UiPatch;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** "Choose tools" on an agent's Tools tab over HTTP; {@link AgentToolPickerUiService} does the work. */
@RestController
@RequestMapping(AgentRoutes.API)
public class AgentToolPickerUiController {

    private final AgentToolPickerUiService service;

    public AgentToolPickerUiController(AgentToolPickerUiService service) {
        this.service = service;
    }

    @GetMapping(AgentToolPickerRoutes.PICKER)
    public UiPatch toolPickerDialog(@PathVariable("id") String idValue, @CurrentUser UserId user) {
        return service.toolPickerDialog(idValue, user);
    }

    @PostMapping(AgentToolPickerRoutes.PICKER)
    public UiPatch setTool(@PathVariable("id") String idValue, @RequestParam String tool,
                           @RequestParam ToolState state, @CurrentUser UserId user) {
        return service.setTool(idValue, tool, state, user);
    }

    @PostMapping(AgentToolPickerRoutes.GROUP)
    public UiPatch setToolGroup(@PathVariable("id") String idValue, @RequestParam String group,
                                @RequestParam ToolState state, @CurrentUser UserId user) {
        return service.setToolGroup(idValue, group, state, user);
    }
}
