package ai.mindconnect.agent.management.skill.service;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The stored skills as whoever the current work runs for may write them — whoever saves: the REST API, the
 * admin UI, an installer. Saving and deleting a skill needs {@link AccessAction#MANAGE} on it, asked of the
 * installation's {@link AccessGuard}, a rename under the stored and under the new name, and refuses with
 * {@link AccessDeniedException} otherwise. A rename or a delete is told to the {@link AccessGrantFollower}, so
 * that the grants on the skill's name go with it. Every store of skills the registry offers is wrapped in it;
 * where no guard is installed nothing is checked, and where no follower is, nothing is told.
 */
public final class AccessCheckedSkillRepository implements SkillRepository {

    private final SkillRepository skillRepository;
    private final Supplier<Optional<AccessGuard>> guard;
    private final Supplier<Optional<AccessGrantFollower>> follower;

    public AccessCheckedSkillRepository(SkillRepository skillRepository, Supplier<Optional<AccessGuard>> guard,
                                        Supplier<Optional<AccessGrantFollower>> follower) {
        this.skillRepository = skillRepository;
        this.guard = guard;
        this.follower = follower;
    }

    /** {@code stored} as the registry offers it, asking the registry's guard and telling its follower, looked up at each write. */
    public static SkillRepository of(SkillRepository stored, PluginRegistry registry) {
        return new AccessCheckedSkillRepository(stored, () -> registry.find(AccessGuard.class),
                () -> registry.find(AccessGrantFollower.class));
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
        Optional<Skill> before = skill.id() == null ? Optional.empty() : skillRepository.findById(skill.id());
        before.ifPresent(this::manage);
        manage(skill);
        Skill saved = skillRepository.save(skill);
        before.ifPresent(stored -> follower.get().ifPresent(found ->
                found.renamed(resource(stored), resource(saved))));
        return saved;
    }

    @Override
    public void deleteById(SkillId id) {
        Optional<Skill> before = skillRepository.findById(id);
        before.ifPresent(this::manage);
        skillRepository.deleteById(id);
        before.ifPresent(gone -> follower.get().ifPresent(found -> found.deleted(resource(gone))));
    }

    private void manage(Skill skill) {
        guard.get().ifPresent(found -> found.require(AccessAction.MANAGE, resource(skill)));
    }

    private static AccessResource.Skill resource(Skill skill) {
        return AccessResource.Skill.of(skill.name());
    }
}
