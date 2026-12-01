package ai.mindconnect.agent.session.directory;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

import ai.mindconnect.agent.loop.adapter.file.DirectorySkillResolver;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionSkillResolver;

/**
 * The skills an agent may load in a session from files: the user's own and
 * those of the project the session works in ({@code .mindconnect/skills}).
 * Read anew for every call, so an edited skill holds from the next turn on.
 *
 * <p>Two skills of the same name are one skill: the project's wins. A
 * project that disagrees with the user about how its reports are written is
 * right about its own reports, which is the whole reason its file is there.
 */
final class SkillFiles implements SessionSkillResolver {

    /** Where a project keeps its skills, relative to the working directory. */
    static final String PROJECT_DIR = ".mindconnect/skills";

    private final UserSkillDirectory userSkillDirectory;

    SkillFiles(UserSkillDirectory userSkillDirectory) {
        this.userSkillDirectory = userSkillDirectory;
    }

    @Override
    public SkillResolver forSession(Session session) {
        SkillResolver merged = SkillResolver.combined(List.of(
                found(new DirectorySkillResolver(projectDirectory(session)), ProjectAgentFiles.ORIGIN),
                found(userSkillDirectory.skillResolver(session.userId() == null ? null : session.userId().value()),
                        UserAgentFiles.ORIGIN)));
        return () -> merged.all().stream().sorted(Comparator.comparing(SkillDefinition::name)).toList();
    }

    /** The skills of {@code skillResolver}, each said to come from {@code origin}. */
    private static SkillResolver found(SkillResolver skillResolver, String origin) {
        return () -> skillResolver.all().stream().map(skill -> skill.withOrigin(origin)).toList();
    }

    /** {@code <workingDir>/.mindconnect/skills}, or {@code null} for a session that works nowhere in particular. */
    private static Path projectDirectory(Session session) {
        if (!(session.metadata().get(Session.WORKING_DIRECTORY) instanceof String working)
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
