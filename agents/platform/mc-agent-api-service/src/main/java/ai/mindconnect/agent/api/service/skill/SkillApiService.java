package ai.mindconnect.agent.api.service.skill;

import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.jackson.MergePatch;

/**
 * The skills of the REST API, one method per endpoint: a body or a merge patch read into a skill and the version a
 * patch names; showing and changing is {@link SkillEditingService}'s.
 */
public final class SkillApiService {

    private final SkillEditingService editing;
    private final ScopeSupplier scope;
    /** Reads a body or a merge patch into a skill, refusing a field it does not have as INVALID. */
    private final MergePatch mergePatch;

    /** @param json how a skill is read from JSON */
    public SkillApiService(SkillEditingService editing, ScopeSupplier scope, ObjectMapper json) {
        this.editing = editing;
        this.scope = scope;
        this.mergePatch = new MergePatch(json);
    }

    public List<Skill> getSkills() {
        return editing.getSkills(scope.get().user());
    }

    public Skill getSkill(SkillId id) {
        return editing.getSkill(id, scope.get().user());
    }

    /** The skill as Markdown with its front matter, as a {@code SKILL.md} file holds it. */
    public String markdown(SkillId id) {
        return editing.getSkill(id, scope.get().user()).toMarkdown();
    }

    /**
     * A new stored skill as {@code body} describes it, over the defaults of a new one.
     *
     * @throws DomainException INVALID for a field a skill does not have
     */
    public Skill create(JsonNode body) {
        return editing.create(mergePatch.apply(SkillEditingService.draft(), body, Skill.class));
    }

    /** The stored skill with {@code patch} merged over it, as of the version the patch names, if any. */
    public Skill update(SkillId id, JsonNode patch) {
        return editing.update(id, Optional.ofNullable(MergePatch.version(patch)), mergePatch.of(patch, Skill.class),
                scope.get().user());
    }

    public void delete(SkillId id) {
        editing.delete(id, scope.get().user());
    }
}
