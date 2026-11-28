package ai.mindconnect.agent.cli.local.file;

import java.util.List;

import ai.mindconnect.agent.capabilities.adapter.file.DirectorySkillResolver;
import ai.mindconnect.agent.capabilities.port.out.SkillResolver;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.capabilities.skill.SessionSkillResolver;

/**
 * Skills as folders: {@code .mc/skills/<name>/SKILL.md} in the working
 * directory and in the home. Every agent is offered all of them; where both
 * places have a skill of one name, the working directory's is the skill.
 *
 * <pre>
 * ---
 * description: How a briefing is laid out. Load before writing one.
 * allowed-tools: write_file
 * ---
 * A briefing starts with …
 * </pre>
 */
public final class FileSkillResolver implements SessionSkillResolver {

    private final HarnessDirectories directories;

    public FileSkillResolver(HarnessDirectories directories) {
        this.directories = directories;
    }

    @Override
    public SkillResolver forSession(Session session) {
        List<SkillResolver> byPlace = directories.configDirectories(session).stream()
                .<SkillResolver>map(config -> new DirectorySkillResolver(config.resolve("skills")))
                .toList();
        return SkillResolver.firstOf(byPlace);
    }
}
