package ai.mindconnect.agent.management.skill;

import java.util.List;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.domain.SkillId;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.common.DomainException;

/**
 * Showing and changing skills the way a person edits them, whatever the client: the stored ones, through the
 * runtime's {@link SkillRepository}, which asks the access policy and keeps the name rule, then the own
 * {@code SKILL.md} files of the user the work runs for, which are read where they lie and changed there. What
 * the store owns of a skill (id, origin, times, version) is the store's.
 *
 * <p>A missing skill is {@link DomainException} NOT_FOUND, an edit no skill could be saved with INVALID, a name
 * another skill has NAME_TAKEN, a change of a user's file {@link #READ_ONLY}; a version that is no longer the
 * stored one is a {@link ai.mindconnect.common.StaleVersionException}.
 */
public interface SkillEditingService {

    /** The code of the refusal to change a user's own skill file. */
    String READ_ONLY = "READ_ONLY";

    /** The stored skills the caller may read, switched-off ones included, then the caller's own files. */
    List<Skill> getSkills();

    /** The stored skill of this id, else the caller's file of this name, which is its id. */
    Skill getSkill(SkillId id);

    /** A new stored skill; whatever it says of its id, origin, times and version is the store's to set. */
    Skill create(Skill skill);

    /** The stored skill as {@code change} makes it, refused if it is no longer {@code expectedVersion}. */
    Skill update(SkillId id, long expectedVersion, UnaryOperator<Skill> change);

    /** The stored skill as {@code change} makes it of the one stored now, whatever its version. */
    Skill update(SkillId id, UnaryOperator<Skill> change);

    void delete(SkillId id);

    /** What a new skill is before anything is said of it: switched on, in the general group, without tools. */
    static Skill draft() {
        return Skill.create(null, null, null, null, List.of());
    }
}
