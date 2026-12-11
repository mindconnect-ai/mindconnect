package ai.mindconnect.agent.management.skill.service;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The stored skills as whoever the current work runs for may use them — the user of the thread's scope, or the
 * system where the scope has none — whoever asks: the REST API, the admin UI, an installer. A skill the
 * installation's {@link AccessGuard} does not let them {@link AccessAction#READ read} is not there for them;
 * saving and deleting one needs {@link AccessAction#MANAGE} and refuses with {@link AccessDeniedException}
 * otherwise. A name no model could type is refused ({@link DomainException} INVALID), one another stored skill
 * has too (NAME_TAKEN). A rename or a delete is told to the guard, so that the grants on the skill's name go
 * with it. Every store of skills the registry offers is wrapped in it; the guard is asked at each call, and
 * where none is installed nothing is checked.
 */
public final class AccessCheckedSkillRepository implements SkillRepository {

    private final SkillRepository skillRepository;
    private final Supplier<Optional<AccessGuard>> guard;

    public AccessCheckedSkillRepository(SkillRepository skillRepository, Supplier<Optional<AccessGuard>> guard) {
        this.skillRepository = skillRepository;
        this.guard = guard;
    }

    /** {@code stored} as the registry offers it, checked by the registry's guard, looked up at each call. */
    public static SkillRepository of(SkillRepository stored, PluginRegistry registry) {
        return new AccessCheckedSkillRepository(stored, () -> registry.find(AccessGuard.class));
    }

    @Override
    public List<Skill> findAll() {
        return skillRepository.findAll().stream().filter(this::reads).toList();
    }

    @Override
    public Optional<Skill> findById(SkillId id) {
        return skillRepository.findById(id).filter(this::reads);
    }

    @Override
    public Optional<Skill> findByName(String name) {
        return skillRepository.findByName(name).filter(this::reads);
    }

    /** A stored skill may be changed by who may manage it as stored, a new one by who may manage it as given. */
    @Override
    public Skill save(Skill skill) {
        Optional<Skill> before = skill.id() == null ? Optional.empty() : skillRepository.findById(skill.id());
        manage(before.orElse(skill));
        requireUsableName(skill);
        Skill saved = skillRepository.save(skill);
        before.ifPresent(stored -> guard.get().ifPresent(found -> found.renamed(resource(stored), resource(saved))));
        return saved;
    }

    @Override
    public void deleteById(SkillId id) {
        Optional<Skill> before = skillRepository.findById(id);
        before.ifPresent(this::manage);
        skillRepository.deleteById(id);
        before.ifPresent(gone -> guard.get().ifPresent(found -> found.deleted(resource(gone))));
    }

    /**
     * A name a model can type, and no other stored skill's, whatever its case: the runtime finds skills by
     * name ignoring case, so a second one would never be reached. Every stored skill counts, one the caller may
     * not read too, and the refusal names none of them.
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

    private void manage(Skill skill) {
        guard.get().ifPresent(found -> found.require(AccessAction.MANAGE, resource(skill)));
    }

    private boolean reads(Skill skill) {
        return guard.get().map(found -> found.allows(AccessAction.READ, resource(skill))).orElse(true);
    }

    private static AccessResource.Skill resource(Skill skill) {
        return AccessResource.Skill.of(skill.name());
    }
}
