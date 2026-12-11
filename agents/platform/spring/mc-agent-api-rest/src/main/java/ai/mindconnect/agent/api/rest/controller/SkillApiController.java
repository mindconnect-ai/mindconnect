package ai.mindconnect.agent.api.rest.controller;

import java.util.List;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.api.service.SkillEdit;
import ai.mindconnect.agent.api.service.SkillService;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * External REST API for the skills of the caller's namespace: what {@link SkillService} does, as JSON. The
 * stored skills are changed here; the caller's own {@code SKILL.md} files are listed and read, and changed where
 * they lie. A skill is taken in as a {@link SkillEdit}; a refusal is an
 * {@link ai.mindconnect.agent.api.service.ApiError} ({@link ApiErrorAdvice}).
 */
@Tag(name = "Skills", description = "Instruction packs an agent loads on demand: only name and "
        + "description are in its prompt, the body arrives when it calls the skill tool.")
@RestController
@RequestMapping("/api/skills")
public class SkillApiController {

    private static final String REFUSALS = " Refused with 400 (INVALID) for a name no model could type or empty "
            + "instructions, 403 (FORBIDDEN) when the caller may not manage the skill, 404 (NOT_FOUND) for a skill "
            + "the caller cannot see, 409 for a name another skill has (NAME_TAKEN), a `version` that is no longer "
            + "the stored one (STALE_VERSION, with expectedVersion and storedVersion) or a skill of the caller's own "
            + "files (READ_ONLY); the body is {error, code}.";

    private final SkillService skillService;

    public SkillApiController(SkillService skillService) {
        this.skillService = skillService;
    }

    @Operation(summary = "List skills",
            description = "The stored skills the caller may read, switched-off ones included, then the caller's own "
                    + "SKILL.md files (source USER), whose id is their name.")
    @GetMapping
    public List<Skill> getSkills(@CurrentUser UserId caller) {
        return skillService.getSkills(caller);
    }

    @Operation(summary = "Get a skill", description = "A stored skill by its id, or one of the caller's own files "
            + "by its name.")
    @GetMapping("/{id}")
    public Skill getSkill(@PathVariable String id, @CurrentUser UserId caller) {
        return skillService.getSkill(SkillId.of(id), caller);
    }

    @Operation(summary = "Get a skill as SKILL.md",
            description = "The skill in the portable form: front matter with name, group, description "
                    + "and tools, then the instructions. Drop it into a project's "
                    + ".mindconnect/skills/ to carry it with the code. A missing skill is a 404 with the body "
                    + "{error, code}.")
    @GetMapping(value = "/{id}/markdown", produces = MediaType.TEXT_MARKDOWN_VALUE)
    public String markdown(@PathVariable String id, @CurrentUser UserId caller) {
        return skillService.getSkill(SkillId.of(id), caller).toMarkdown();
    }

    @Operation(summary = "Create a skill",
            description = "Takes the fields of an update; `name` and `instructions` are needed. `group` defaults to "
                    + "general, `enabled` to true." + REFUSALS)
    @PostMapping
    public Skill create(@RequestBody SkillEdit edit) {
        return skillService.create(edit);
    }

    @Operation(summary = "Update a skill",
            description = "A field left out (or null) keeps its value; \"\" clears `description` and puts the skill "
                    + "back into the general `group`, and is refused for `name` and `instructions`. `tools` replaces "
                    + "the whole list, [] clears it. Send `version` as read to have the update refused when the "
                    + "skill was saved since; without it the update is made to the skill as stored." + REFUSALS)
    @PutMapping("/{id}")
    public Skill update(@PathVariable String id, @RequestBody SkillEdit edit, @CurrentUser UserId caller) {
        return skillService.update(SkillId.of(id), edit, caller);
    }

    @Operation(summary = "Delete a skill", description = "A stored skill; one of the caller's files is deleted where "
            + "it lies." + REFUSALS)
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id, @CurrentUser UserId caller) {
        skillService.delete(SkillId.of(id), caller);
        return ResponseEntity.noContent().build();
    }
}
