package ai.mindconnect.agent.sdk.inmemory;

import java.util.List;

import ai.mindconnect.agent.capabilities.domain.SkillDefinition;
import ai.mindconnect.agent.capabilities.port.out.SkillResolver;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.capabilities.skill.SessionSkillResolver;

/** Skills built in code and handed over as a list, the same for every session. */
public final class InMemorySkillResolver implements SessionSkillResolver {

    private final SkillResolver skills;

    public InMemorySkillResolver(List<SkillDefinition> skills) {
        this.skills = SkillResolver.of(skills.toArray(SkillDefinition[]::new));
    }

    @Override
    public SkillResolver forSession(Session session) {
        return skills;
    }
}
