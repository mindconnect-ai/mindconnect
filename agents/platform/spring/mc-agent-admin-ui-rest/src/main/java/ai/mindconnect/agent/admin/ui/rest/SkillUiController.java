package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.service.SkillUiService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * A skill's {@code SKILL.md} over HTTP. The other skill screens are endpoints of {@link SkillUiService}; this one
 * answers {@code text/markdown}, which an endpoint cannot.
 */
@RestController
public class SkillUiController {

    private final SkillUiService service;

    public SkillUiController(SkillUiService service) {
        this.service = service;
    }

    @GetMapping(value = SkillUiService.API + "/{id}/markdown", produces = "text/markdown")
    public String markdown(@PathVariable("id") String id, @CurrentUser UserId user) {
        return service.markdown(id, user);
    }
}
