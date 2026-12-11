package ai.mindconnect.agent.api.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.agent.management.skill.domain.SkillSource;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.session.directory.UserSkillDirectory;
import ai.mindconnect.common.DomainException;

/**
 * The skills as the REST API and the admin screens show and change them: the stored ones, which the store
 * checks against the access policy and the name rule, then the caller's own {@code SKILL.md} files, which are
 * read where they lie and changed there. A missing skill is {@link DomainException} NOT_FOUND, an edit no skill
 * could be saved with INVALID, a name another skill has NAME_TAKEN; a version that is no longer the stored one is
 * a {@link ai.mindconnect.common.StaleVersionException}; changing a file is a {@link ConflictException}
 * {@link ApiError.Code#READ_ONLY READ_ONLY}.
 */
public final class SkillService {

    private final SkillRepository skillRepository;
    private final Supplier<Optional<UserSkillDirectory>> userSkillDirectory;

    /**
     * @param skillRepository    the stored skills as the installation guards them
     * @param userSkillDirectory where the users keep their own skills; none where the host reads no such files
     */
    public SkillService(SkillRepository skillRepository, Supplier<Optional<UserSkillDirectory>> userSkillDirectory) {
        this.skillRepository = skillRepository;
        this.userSkillDirectory = userSkillDirectory;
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

    /** A new stored skill; switched on unless the edit says otherwise. */
    public Skill create(SkillEdit edit) {
        Skill skill = Skill.create(edit.name(), edit.group(), edit.description(),
                instructions(edit.instructions() == null ? "" : edit.instructions()), edit.tools());
        if (Boolean.FALSE.equals(edit.enabled())) {
            skill = skill.withFields(skill.name(), skill.description(), skill.instructions(), skill.tools(), false);
        }
        return skillRepository.save(skill);
    }

    /** The stored skill with what {@code edit} changes, against its {@link SkillEdit#version() version} if it names one. */
    public Skill update(SkillId id, SkillEdit edit, UserId caller) {
        Skill stored = stored(id, caller);
        Skill edited = stored.withFields(
                edit.name() != null ? edit.name() : stored.name(),
                edit.description() != null ? edit.description() : stored.description(),
                edit.instructions() != null ? instructions(edit.instructions()) : stored.instructions(),
                edit.tools() != null ? edit.tools() : stored.tools(),
                edit.enabled() != null ? edit.enabled() : stored.enabled());
        if (edit.group() != null) edited = edited.withGroup(edit.group());
        return skillRepository.save(edited.withVersion(edit.version()));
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
        if (instructions.isBlank()) throw DomainException.invalid("A skill needs instructions");
        return instructions;
    }

    private Optional<Skill> file(SkillId id, UserId caller) {
        return files(caller).stream().filter(skill -> skill.id().equals(id)).findFirst();
    }

    private List<Skill> files(UserId caller) {
        return userSkillDirectory.get().map(directory -> directory.skillResolver(caller.value()).all().stream()
                .map(file -> Skill.of(file, null, SkillSource.USER)).toList()).orElse(List.of());
    }
}
