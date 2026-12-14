package ai.mindconnect.agent.api.service.skill;

import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.jackson.MergePatch;

/**
 * The skills of the REST API, one method per endpoint: a body or a merge patch read into a skill and the version a
 * patch names; showing and changing is {@link SkillEditingService}'s.
 */
public final class SkillApiService {

    private final SkillEditingService editing;
    /** Reads a body or a merge patch into a skill, refusing a field it does not have as INVALID. */
    private final MergePatch mergePatch;

    /** @param json how a skill is read from JSON */
    public SkillApiService(SkillEditingService editing, ObjectMapper json) {
        this.editing = editing;
        this.mergePatch = new MergePatch(json);
    }

    public List<Skill> getSkills(UserId caller) {
        return editing.getSkills(caller);
    }

    public Skill getSkill(SkillId id, UserId caller) {
        return editing.getSkill(id, caller);
    }

    /** The skill as Markdown with its front matter, as a {@code SKILL.md} file holds it. */
    public String markdown(SkillId id, UserId caller) {
        return editing.getSkill(id, caller).toMarkdown();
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
    public Skill update(SkillId id, JsonNode patch, UserId caller) {
        return editing.update(id, Optional.ofNullable(MergePatch.version(patch)), mergePatch.of(patch, Skill.class),
                caller);
    }

    public void delete(SkillId id, UserId caller) {
        editing.delete(id, caller);
    }
}
