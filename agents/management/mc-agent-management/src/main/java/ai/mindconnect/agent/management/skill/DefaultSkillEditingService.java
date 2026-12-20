package ai.mindconnect.agent.management.skill;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.agent.management.skill.domain.SkillSource;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.directory.UserSkillDirectory;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The skill editing on the registry's {@link SkillRepository}, asked per call: where the access plugin decorates
 * it, every read and write of a stored skill is checked as the caller's. The caller's own files are those of the
 * user of the thread's scope in the registry's {@link UserSkillDirectory}: none for the system or nobody, and none
 * where there is no such directory.
 */
public final class DefaultSkillEditingService implements SkillEditingService {

    private final PluginRegistry registry;

    public DefaultSkillEditingService(PluginRegistry registry) {
        this.registry = registry;
    }

    @Override
    public List<Skill> getSkills() {
        List<Skill> skills = new ArrayList<>(skillRepository().findAll());
        skills.addAll(files());
        return List.copyOf(skills);
    }

    @Override
    public Skill getSkill(SkillId id) {
        return skillRepository().findById(id).or(() -> file(id))
                .orElseThrow(() -> NotFoundException.of("Skill", id.value()));
    }

    @Override
    public Skill create(Skill skill) {
        Instant now = Instant.now();
        return skillRepository().save(new Skill(SkillId.random(), skill.name(), skill.description(), skill.group(),
                instructions(skill.instructions()), skill.tools(), skill.enabled(), SkillSource.MANAGED, null, now, now,
                null));
    }

    @Override
    public Skill update(SkillId id, long expectedVersion, UnaryOperator<Skill> change) {
        return save(stored(id), change, expectedVersion);
    }

    @Override
    public Skill update(SkillId id, UnaryOperator<Skill> change) {
        return save(stored(id), change, null);
    }

    @Override
    public void delete(SkillId id) {
        skillRepository().deleteById(stored(id).id());
    }

    /** The stored skill as {@code change} makes it; its id, origin and time of creation stay. */
    private Skill save(Skill stored, UnaryOperator<Skill> change, Long expectedVersion) {
        Skill changed = change.apply(stored);
        return skillRepository().save(new Skill(stored.id(), changed.name(), changed.description(), changed.group(),
                instructions(changed.instructions()), changed.tools(), changed.enabled(), stored.source(),
                stored.directory(), stored.createdAt(), Instant.now(), expectedVersion));
    }

    /** The stored skill to change; one of the caller's files is changed where it lies. */
    private Skill stored(SkillId id) {
        Optional<Skill> stored = skillRepository().findById(id);
        if (stored.isPresent()) return stored.get();
        if (file(id).isPresent()) {
            throw new DomainException(READ_ONLY, "Skill '" + id.value()
                    + "' is a SKILL.md file of the user's own and is changed in that file");
        }
        throw NotFoundException.of("Skill", id.value());
    }

    /** A skill's instructions are what it is: empty ones would hand the agent nothing. */
    private static String instructions(String instructions) {
        if (instructions == null || instructions.isBlank()) throw DomainException.invalid("A skill needs instructions");
        return instructions;
    }

    private Optional<Skill> file(SkillId id) {
        return files().stream().filter(skill -> skill.id().equals(id)).findFirst();
    }

    private List<Skill> files() {
        UserId caller = registry.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local).get().user();
        Optional<UserSkillDirectory> userSkillDirectory = registry.find(UserSkillDirectory.class);
        if (caller == null || userSkillDirectory.isEmpty()) return List.of();
        return userSkillDirectory.get().skillResolver(caller.value()).all().stream()
                .map(file -> Skill.of(file, null, SkillSource.USER)).toList();
    }

    private SkillRepository skillRepository() {
        return registry.get(SkillRepository.class);
    }
}
