package ai.mindconnect.namespace.access.check;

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

/**
 * The stored skills as whoever the current work runs for may use them — the user of the thread's scope, or the
 * system where the scope has none — whoever asks: the REST API, the admin UI, an installer. A skill the
 * installation's {@link AccessGuard} does not let them {@link AccessAction#READ read} is not there for them;
 * saving and deleting one needs {@link AccessAction#MANAGE} and refuses with {@link AccessDeniedException}
 * otherwise. A rename or a delete is told to the guard, so that the grants on the skill's name go with it; the
 * name rules are the store's. Every store of skills the registry offers is wrapped in it; the guard is asked at each call, and
 * where none is installed nothing is checked.
 */
public final class AccessCheckedSkillRepository implements SkillRepository {

    private final SkillRepository skillRepository;
    private final Supplier<Optional<AccessGuard>> guard;

    public AccessCheckedSkillRepository(SkillRepository skillRepository, Supplier<Optional<AccessGuard>> guard) {
        this.skillRepository = skillRepository;
        this.guard = guard;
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
