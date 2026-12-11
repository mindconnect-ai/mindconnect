package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.route.AgentRoutes;
import ai.mindconnect.adminui.ui.route.AgentToolRoutes;
import ai.mindconnect.adminui.ui.service.AgentToolUiService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agentrest.auth.CurrentUser;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** The tools of an agent over HTTP; {@link AgentToolUiService} does the work. */
@RestController
@RequestMapping(AgentRoutes.API)
public class AgentToolUiController {

    private final AgentToolUiService service;

    public AgentToolUiController(AgentToolUiService service) {
        this.service = service;
    }

    @GetMapping(AgentToolRoutes.NEW)
    public UiPage newToolForm(@PathVariable("id") String idValue) {
        return service.newToolForm(idValue);
    }

    @GetMapping(AgentToolRoutes.NEW_BUNDLE)
    public UiPage newToolBundleForm(@PathVariable("id") String idValue) {
        return service.newToolBundleForm(idValue);
    }

    @PostMapping(AgentToolRoutes.BUNDLE)
    public UiPage addToolBundle(@PathVariable("id") String idValue, @RequestBody Map<String, Object> raw,
                                @CurrentUser UserId user) {
        return service.addToolBundle(idValue, raw, user);
    }

    @GetMapping(AgentToolRoutes.TOOL)
    public UiPage viewTool(@PathVariable("id") String idValue, @PathVariable("toolId") String toolIdValue) {
        return service.viewTool(idValue, toolIdValue);
    }

    @GetMapping(AgentToolRoutes.EDIT)
    public UiPage editToolForm(@PathVariable("id") String idValue, @PathVariable("toolId") String toolIdValue) {
        return service.editToolForm(idValue, toolIdValue);
    }

    @GetMapping(AgentToolRoutes.TEST)
    public UiPatch testToolDialog(@PathVariable("id") String idValue, @PathVariable("toolId") String toolIdValue) {
        return service.testToolDialog(idValue, toolIdValue);
    }

    @PostMapping(AgentToolRoutes.TEST)
    public UiPatch runToolTest(@PathVariable("id") String idValue, @PathVariable("toolId") String toolIdValue,
                               @RequestBody Map<String, Object> raw) {
        return service.runToolTest(idValue, toolIdValue, raw);
    }

    /** A {@link UiPage}, or a {@link UiPatch} toast that keeps the form. */
    @PostMapping(AgentToolRoutes.TOOLS)
    public Object addTool(@PathVariable("id") String idValue, @RequestBody Map<String, Object> raw,
                          @CurrentUser UserId user) {
        return service.addTool(idValue, raw, user);
    }

    /** A {@link UiPage}, or a {@link UiPatch} toast that keeps the form. */
    @PutMapping(AgentToolRoutes.TOOL)
    public Object updateTool(@PathVariable("id") String idValue, @PathVariable("toolId") String toolIdValue,
                             @RequestBody Map<String, Object> raw, @CurrentUser UserId user) {
        return service.updateTool(idValue, toolIdValue, raw, user);
    }

    @DeleteMapping(AgentToolRoutes.TOOL)
    public UiPatch deleteTool(@PathVariable("id") String idValue, @PathVariable("toolId") String toolIdValue,
                              @CurrentUser UserId user) {
        return service.deleteTool(idValue, toolIdValue, user);
    }
}
