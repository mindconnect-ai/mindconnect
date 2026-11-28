package ai.mindconnect.agent.management.directory;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

import ai.mindconnect.agent.capabilities.adapter.file.DirectorySkillResolver;
import ai.mindconnect.agent.capabilities.domain.SkillDefinition;
import ai.mindconnect.agent.capabilities.port.out.SkillResolver;
import ai.mindconnect.agent.management.api.ManagedSession;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.capabilities.skill.SessionSkillResolver;
import ai.mindconnect.agent.skill.domain.Skill;
import ai.mindconnect.agent.skill.port.out.SkillRepository;

/**
 * The skills an agent may load in a session, from three places: the ones
 * the installation stores, the user's own files, and the files of the
 * project the session works in ({@code .mindconnect/skills}). Read anew for
 * every call, so an edited skill holds from the next turn on.
 *
 * <p>Two skills of the same name are one skill: the more specific source
 * wins, project over user over stored. A project that disagrees with the
 * installation about how its reports are written is right about its own
 * reports, which is the whole reason its file is there.
 */
final class SkillSourceResolver implements SessionSkillResolver {

    /** Where a project keeps its skills, relative to the working directory. */
    static final String PROJECT_DIR = ".mindconnect/skills";

    private final Supplier<SkillRepository> stored;
    private final UserSkillDirectory userSkills;

    SkillSourceResolver(Supplier<SkillRepository> stored, UserSkillDirectory userSkills) {
        this.stored = stored;
        this.userSkills = userSkills;
    }

    @Override
    public SkillResolver forSession(Session session) {
        SkillResolver merged = SkillResolver.firstOf(List.of(
                new DirectorySkillResolver(projectDirectory(session)),
                userSkills.skillResolver(session.userId() == null ? null : session.userId().value()),
                () -> stored.get().findAll().stream().filter(Skill::enabled).map(Skill::definition).toList()));
        return () -> merged.all().stream().sorted(Comparator.comparing(SkillDefinition::name)).toList();
    }

    /** {@code <workingDir>/.mindconnect/skills}, or {@code null} for a session that works nowhere in particular. */
    private static Path projectDirectory(Session session) {
        if (!(session.metadata().get(ManagedSession.WORKING_DIRECTORY) instanceof String working)
                || working.isBlank()) {
            return null;
        }
        try {
            return Path.of(working).resolve(PROJECT_DIR);
        } catch (InvalidPathException e) {
            return null;
        }
    }
}
