package ai.mindconnect.agent.api.rest.service;

import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;

import java.util.Optional;

/**
 * The rule a skill obeys before it is stored: a name a model can type, and
 * no other stored skill with that name, whatever its case — the runtime
 * resolves skills by name ignoring case, so a second one would never be reached.
 */
public final class SkillNameRule {

    /** What is wrong with a skill's name. */
    public enum Violation {
        /** Not lower-case letters, digits and dashes, or too long. */
        UNUSABLE,
        /** Another stored skill already has it. */
        TAKEN
    }

    private SkillNameRule() {
    }

    /** Why {@code skill} cannot be saved into {@code repository}, or empty when it can. */
    public static Optional<Violation> violation(Skill skill, SkillRepository repository) {
        if (!skill.hasValidName()) return Optional.of(Violation.UNUSABLE);
        boolean taken = repository.findAll().stream()
                .anyMatch(other -> other.name().equalsIgnoreCase(skill.name())
                        && !other.id().equals(skill.id()));
        return taken ? Optional.of(Violation.TAKEN) : Optional.empty();
    }
}
