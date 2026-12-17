package ai.mindconnect.agent.api.service.skill;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.skill.SkillEditingService;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.jackson.MergePatch;

/**
 * The skills of the REST API, one method per endpoint: a body or a merge patch read into a skill and the version a
 * patch names; showing and changing is the runtime's {@link SkillEditingService}'s.
 */
public final class SkillApiService {

    private final ManagementRuntime runtime;
    private final MergePatch mergePatch;

    public SkillApiService(ManagementRuntime runtime, ObjectMapper json) {
        this.runtime = runtime;
        this.mergePatch = new MergePatch(json);
    }

    public List<Skill> getSkills() {
        return editing().getSkills().stream().map(SkillApiService::shown).toList();
    }

    public Skill getSkill(SkillId id) {
        return shown(editing().getSkill(id));
    }

    public String markdown(SkillId id) {
        return editing().getSkill(id).toMarkdown();
    }

    public Skill create(JsonNode body) {
        return editing().create(mergePatch.apply(SkillEditingService.draft(), body, Skill.class));
    }

    public Skill update(SkillId id, JsonNode patch) {
        Long version = MergePatch.version(patch);
        return version == null ? editing().update(id, mergePatch.of(patch, Skill.class))
                : editing().update(id, version, mergePatch.of(patch, Skill.class));
    }

    public void delete(SkillId id) {
        editing().delete(id);
    }

    private SkillEditingService editing() {
        return runtime.get(SkillEditingService.class);
    }

    /** The skill as a client sees it: without the directory on the server a file of the caller's lies in. */
    private static Skill shown(Skill skill) {
        return skill.from(skill.source(), null);
    }
}
