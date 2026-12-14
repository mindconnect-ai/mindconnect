package ai.mindconnect.agent.api.service.skill;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.ApiError;
import ai.mindconnect.agent.api.service.ConflictException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.agent.management.skill.domain.SkillSource;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.session.directory.UserSkillDirectory;
import ai.mindconnect.common.DomainException;

/**
 * Showing and changing skills the way this installation does it, for the REST API ({@link SkillApiService}) and
 * the admin screens alike: the stored ones, which the store
 * checks against the access policy and the name rule, then the caller's own {@code SKILL.md} files, which are
 * read where they lie and changed there. A skill is the runtime's own {@link Skill}, taken whole or as a change of
 * the stored one; what the store owns of it — id, origin, times, version — is the store's. A missing skill is {@link DomainException} NOT_FOUND, an edit no skill
 * could be saved with INVALID, a name another skill has NAME_TAKEN; a version that is no longer the stored one is
 * a {@link ai.mindconnect.common.StaleVersionException}; changing a file is a {@link ConflictException}
 * {@link ApiError.Code#READ_ONLY READ_ONLY}.
 */
public final class SkillEditingService {

    private final SkillRepository skillRepository;
    private final ManagementRuntime runtime;

    /**
     * @param skillRepository the stored skills as the installation guards them
     * @param runtime         where the users' own skill files are found ({@link UserSkillDirectory}); none where the
     *                        host reads no such files
     */
    public SkillEditingService(SkillRepository skillRepository, ManagementRuntime runtime) {
        this.skillRepository = skillRepository;
        this.runtime = runtime;
    }

    /** The stored skills the caller may read, switched-off ones included, then the caller's own files. */
    public List<Skill> getSkills(UserId caller) {
        List<Skill> skills = new ArrayList<>(skillRepository.findAll());
        skills.addAll(files(caller));
        return List.copyOf(skills);
    }

    /** The stored skill of this id, else the caller's file of this name, which is its id. */
    public Skill getSkill(SkillId id, UserId caller) {
        return skillRepository.findById(id).or(() -> file(id, caller))
                .orElseThrow(() -> DomainException.notFound("Skill", id.value()));
    }

    /** What a new skill is before anything is said of it: switched on, in the general group, without tools. */
    public static Skill draft() {
        return Skill.create(null, null, null, null, List.of());
    }

    /** A new stored skill; whatever it says of its id, origin, times and version is the store's to set. */
    public Skill create(Skill skill) {
        Instant now = Instant.now();
        return skillRepository.save(new Skill(SkillId.random(), skill.name(), skill.description(), skill.group(),
                instructions(skill.instructions()), skill.tools(), skill.enabled(), SkillSource.MANAGED, null, now, now,
                null));
    }

    /**
     * The stored skill as {@code change} makes it; its id, origin and time of creation stay.
     *
     * @param expectedVersion the skill's version as read: a save over a later one is refused; empty changes the
     *                        skill as stored
     */
    public Skill update(SkillId id, Optional<Long> expectedVersion, UnaryOperator<Skill> change, UserId caller) {
        Skill stored = stored(id, caller);
        Skill changed = change.apply(stored);
        return skillRepository.save(new Skill(stored.id(), changed.name(), changed.description(), changed.group(),
                instructions(changed.instructions()), changed.tools(), changed.enabled(), stored.source(),
                stored.directory(), stored.createdAt(), Instant.now(), expectedVersion.orElse(null)));
    }

    public void delete(SkillId id, UserId caller) {
        skillRepository.deleteById(stored(id, caller).id());
    }

    /** The stored skill to change; one of the caller's files is changed where it lies. */
    private Skill stored(SkillId id, UserId caller) {
        Optional<Skill> stored = skillRepository.findById(id);
        if (stored.isPresent()) return stored.get();
        if (file(id, caller).isPresent()) {
            throw new ConflictException(ApiError.Code.READ_ONLY, "Skill '" + id.value()
                    + "' is a SKILL.md file of the user's own and is changed in that file");
        }
        throw DomainException.notFound("Skill", id.value());
    }

    /** A skill's instructions are what it is: empty ones would hand the agent nothing. */
    private static String instructions(String instructions) {
        if (instructions == null || instructions.isBlank()) throw DomainException.invalid("A skill needs instructions");
        return instructions;
    }

    private Optional<Skill> file(SkillId id, UserId caller) {
        return files(caller).stream().filter(skill -> skill.id().equals(id)).findFirst();
    }

    private List<Skill> files(UserId caller) {
        return userSkillDirectory().map(directory -> directory.skillResolver(caller.value()).all().stream()
                .map(file -> Skill.of(file, null, SkillSource.USER)).toList()).orElse(List.of());
    }

    private Optional<UserSkillDirectory> userSkillDirectory() {
        return runtime.find(UserSkillDirectory.class);
    }
}
