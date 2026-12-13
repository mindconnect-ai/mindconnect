package ai.mindconnect.namespace.access.check;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;

/**
 * The stored skills as whoever the current work runs for may use them — the user of the thread's scope, or the
 * system where the scope has none — whoever asks: the REST API, the admin UI, an installer. A skill the
 * installation's {@link AccessGuard} does not let them {@link AccessAction#READ read} is not there for them:
 * not listed, not found, none to change or delete. Saving and deleting one needs {@link AccessAction#MANAGE},
 * a rename under the stored and under the new name, and refuses with {@link AccessDeniedException} otherwise.
 * A rename or a delete is told to the {@link AccessGrantFollower}, so that the grants on the skill's name go
 * with it; each write goes through a {@link DefinitionWrite}, which also reports it to the audit. The name rules
 * are the store's. A session reads the skills as the system and asks {@link AccessAction#USE} for its user
 * itself. The access plugin decorates the registry's store of skills with it ({@link AccessCheck}).
 */
public final class AccessCheckedSkillRepository implements SkillRepository {

    private final SkillRepository skillRepository;
    private final AccessGuard guard;
    private final DefinitionWrite write;

    public AccessCheckedSkillRepository(SkillRepository skillRepository, AccessGuard guard,
                                        AccessGrantFollower follower) {
        this.skillRepository = skillRepository;
        this.guard = guard;
        this.write = new DefinitionWrite(guard, follower);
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

    /** @throws NoSuchElementException for a stored skill one may not read, as there were none */
    @Override
    public Skill save(Skill skill) {
        Optional<Skill> stored = skill.id() == null ? Optional.empty() : skillRepository.findById(skill.id());
        if (stored.isPresent() && !reads(stored.get())) {
            throw new NoSuchElementException("There is no skill " + skill.id().value());
        }
        return write.save(stored.map(AccessCheckedSkillRepository::resource), resource(skill),
                () -> skillRepository.save(skill));
    }

    /** A skill one may not read is not deleted, as one that does not exist. */
    @Override
    public void deleteById(SkillId id) {
        Optional<Skill> stored = skillRepository.findById(id);
        if (stored.isPresent() && !reads(stored.get())) {
            return;
        }
        write.delete(stored.map(AccessCheckedSkillRepository::resource), () -> skillRepository.deleteById(id));
    }

    private boolean reads(Skill skill) {
        return guard.allows(AccessAction.READ, resource(skill));
    }

    private static AccessResource.Skill resource(Skill skill) {
        return AccessResource.Skill.of(skill.name());
    }
}
