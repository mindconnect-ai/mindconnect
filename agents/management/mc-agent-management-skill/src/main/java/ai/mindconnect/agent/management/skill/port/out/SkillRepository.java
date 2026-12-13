package ai.mindconnect.agent.management.skill.port.out;

import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;

import java.util.List;
import java.util.Optional;

/**
 * Outbound port for the skills this installation stores — the ones created
 * in the admin UI, as opposed to those a project or a user keeps in files
 * ({@code DirectorySkillResolver} of mc-agent-loop).
 *
 * <p>{@link #save} carries the same version check every other store here
 * does: a skill saves only against the version it was read with.
 */
public interface SkillRepository {

    /** Every stored skill, by name. */
    List<Skill> findAll();

    Optional<Skill> findById(SkillId id);

    /** Case-insensitive, like every other name lookup in the runtime. */
    default Optional<Skill> findByName(String name) {
        if (name == null) return Optional.empty();
        return findAll().stream()
                .filter(skill -> skill.name().equalsIgnoreCase(name.strip()))
                .findFirst();
    }

    /**
     * Stores the skill and returns it with its new version: a name no model could type, or one another stored
     * skill has, is refused ({@link Skill#validatedAmong}).
     */
    Skill save(Skill skill);

    void deleteById(SkillId id);

    /** A store with nothing in it, for a runtime assembled without one. */
    static SkillRepository empty() {
        return new SkillRepository() {
            @Override public List<Skill> findAll() { return List.of(); }
            @Override public Optional<Skill> findById(SkillId id) { return Optional.empty(); }
            @Override public Skill save(Skill skill) {
                throw new UnsupportedOperationException("This runtime stores no skills");
            }
            @Override public void deleteById(SkillId id) { }
        };
    }
}
