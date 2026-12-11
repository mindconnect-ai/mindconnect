package ai.mindconnect.agent.management.skill.service;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The stored skills, whoever saves — the REST API, the admin UI, an installer: a name no model could type is
 * refused ({@link DomainException} INVALID), one another stored skill has too (NAME_TAKEN); a rename or a
 * delete is told to the installation's {@link AccessGuard}, so that the grants on a skill's name go with it.
 * Every store of skills the registry offers is wrapped in it; where no guard is installed nothing is told.
 */
public final class AccessFollowingSkillRepository implements SkillRepository {

    private final SkillRepository skillRepository;
    private final Supplier<Optional<AccessGuard>> guard;

    public AccessFollowingSkillRepository(SkillRepository skillRepository, Supplier<Optional<AccessGuard>> guard) {
        this.skillRepository = skillRepository;
        this.guard = guard;
    }

    /** {@code stored} as the registry offers it, telling the registry's guard, looked up at each write. */
    public static SkillRepository of(SkillRepository stored, PluginRegistry registry) {
        return new AccessFollowingSkillRepository(stored, () -> registry.find(AccessGuard.class));
    }

    @Override
    public List<Skill> findAll() {
        return skillRepository.findAll();
    }

    @Override
    public Optional<Skill> findById(SkillId id) {
        return skillRepository.findById(id);
    }

    @Override
    public Optional<Skill> findByName(String name) {
        return skillRepository.findByName(name);
    }

    @Override
    public Skill save(Skill skill) {
        requireUsableName(skill);
        Optional<Skill> before = skill.id() == null ? Optional.empty() : skillRepository.findById(skill.id());
        Skill saved = skillRepository.save(skill);
        before.ifPresent(stored -> guard.get().ifPresent(found ->
                found.renamed(AccessResource.Skill.of(stored.name()), AccessResource.Skill.of(saved.name()))));
        return saved;
    }

    @Override
    public void deleteById(SkillId id) {
        Optional<Skill> before = skillRepository.findById(id);
        skillRepository.deleteById(id);
        before.ifPresent(gone -> guard.get().ifPresent(found -> found.deleted(AccessResource.Skill.of(gone.name()))));
    }

    /**
     * A name a model can type, and no other stored skill's, whatever its case: the runtime finds skills by
     * name ignoring case, so a second one would never be reached. Every stored skill counts, and the refusal
     * names none of them.
     */
    private void requireUsableName(Skill skill) {
        if (skill.name() == null || skill.name().isEmpty()) {
            throw DomainException.invalid("A skill needs a name");
        }
        if (!skill.hasValidName()) {
            throw DomainException.invalid("'" + skill.name() + "' cannot be used as a name here: use lower-case "
                    + "letters, digits and dashes, starting with a letter or digit, at most 64 characters.");
        }
        boolean taken = skillRepository.findAll().stream()
                .anyMatch(other -> other.name().equalsIgnoreCase(skill.name()) && !other.id().equals(skill.id()));
        if (taken) {
            throw DomainException.nameTaken("Skill", skill.name());
        }
    }
}
