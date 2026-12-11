package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.route.AgentRoutes;
import ai.mindconnect.adminui.ui.service.AgentUiService;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** The agent screens over HTTP; {@link AgentUiService} does the work. */
@RestController
@RequestMapping(AgentRoutes.API)
public class AgentUiController {

    private final AgentUiService service;

    public AgentUiController(AgentUiService service) {
        this.service = service;
    }

    @GetMapping
    public UiPage list(@RequestParam(required = false) String q) {
        return service.list(q);
    }

    @PostMapping(AgentRoutes.SEARCH)
    public UiPage search(@RequestBody Map<String, Object> raw) {
        return service.search(raw);
    }

    @GetMapping(AgentRoutes.NEW)
    public UiPage newForm() {
        return service.newForm();
    }

    @GetMapping(AgentRoutes.AGENT)
    public UiPage detail(@PathVariable("id") String idValue,
                         @RequestParam(required = false) String section,
                         @RequestParam(required = false) String row,
                         @CurrentUser UserId user) {
        return service.detail(idValue, section, row, user);
    }

    @DeleteMapping(AgentRoutes.SESSION)
    public UiPatch deleteSession(@PathVariable("id") String idValue,
                                 @PathVariable("sessionId") String sessionIdValue,
                                 @CurrentUser UserId user) {
        return service.deleteSession(idValue, sessionIdValue, user);
    }

    @GetMapping(AgentRoutes.EDIT)
    public UiPage editForm(@PathVariable("id") String idValue) {
        return service.editForm(idValue);
    }

    /** A {@link UiPage}, or a {@link UiPatch} toast that keeps the form. */
    @PostMapping
    public Object create(@RequestBody Map<String, Object> raw, @CurrentUser UserId user) {
        return service.create(raw, user);
    }

    /** A {@link UiPage}, or a {@link UiPatch} toast that keeps the form. */
    @PutMapping(AgentRoutes.AGENT)
    public Object update(@PathVariable("id") String idValue,
                         @RequestBody Map<String, Object> raw,
                         @CurrentUser UserId user) {
        return service.update(idValue, raw, user);
    }

    @PostMapping(AgentRoutes.SKILLS_FIELD)
    public UiPatch skillsField(@RequestParam(value = "id", required = false) String idValue,
                               @RequestBody Map<String, Object> raw) {
        return service.skillsField(idValue, raw);
    }

    @PostMapping(AgentRoutes.COPY)
    public UiPage copy(@PathVariable("id") String idValue) {
        return service.copy(idValue);
    }

    @DeleteMapping(AgentRoutes.AGENT)
    public UiPage delete(@PathVariable("id") String idValue) {
        return service.delete(idValue);
    }
}
