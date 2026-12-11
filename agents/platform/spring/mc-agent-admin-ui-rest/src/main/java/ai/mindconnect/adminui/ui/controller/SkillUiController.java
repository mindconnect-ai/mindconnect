package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.route.SkillRoutes;
import ai.mindconnect.adminui.ui.service.SkillUiService;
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

/** The skills screens over HTTP; {@link SkillUiService} does the work. */
@RestController
@RequestMapping(SkillRoutes.API)
public class SkillUiController {

    private final SkillUiService service;

    public SkillUiController(SkillUiService service) {
        this.service = service;
    }

    @GetMapping
    public UiPage list(@CurrentUser UserId user) {
        return service.list(user);
    }

    @PostMapping(SkillRoutes.SEARCH)
    public UiPage search(@RequestBody Map<String, Object> raw, @CurrentUser UserId user) {
        return service.search(raw, user);
    }

    @GetMapping(SkillRoutes.NEW)
    public UiPage newForm() {
        return service.newForm();
    }

    @GetMapping(SkillRoutes.SKILL)
    public UiPage detail(@PathVariable("id") String idValue, @CurrentUser UserId user) {
        return service.detail(idValue, user);
    }

    @GetMapping(SkillRoutes.EDIT)
    public UiPage editForm(@PathVariable("id") String idValue) {
        return service.editForm(idValue);
    }

    @GetMapping(value = SkillRoutes.MARKDOWN, produces = "text/markdown")
    public String markdown(@PathVariable("id") String idValue, @CurrentUser UserId user) {
        return service.markdown(idValue, user);
    }

    /** A {@link UiPage}, or a {@link UiPatch} toast that keeps the form. */
    @PostMapping
    public Object create(@RequestBody Map<String, Object> raw, @CurrentUser UserId user) {
        return service.create(raw, user);
    }

    /** A {@link UiPage}, or a {@link UiPatch} toast that keeps the form. */
    @PutMapping(SkillRoutes.SKILL)
    public Object update(@PathVariable("id") String idValue, @RequestBody Map<String, Object> raw,
                         @CurrentUser UserId user) {
        return service.update(idValue, raw, user);
    }

    @DeleteMapping(SkillRoutes.SKILL)
    public UiPage delete(@PathVariable("id") String idValue, @CurrentUser UserId user) {
        return service.delete(idValue, user);
    }
}
