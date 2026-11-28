package ai.mindconnect.agent.capabilities.adapter.file;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.capabilities.domain.SkillDefinition;
import ai.mindconnect.agent.capabilities.port.out.SkillResolver;

/**
 * The skills kept as files in one directory, read anew each time they are
 * asked for, so a skill written while the program runs is there on the next
 * call. Two layouts, both read:
 *
 * <pre>
 * skills/weekly-report/SKILL.md   ← a directory, and the files it needs beside it
 * skills/release.md               ← a single file, for a skill that needs nothing else
 * </pre>
 *
 * <p>The directory form is the one to reach for when the instructions point
 * at something — a template to fill in, a script to run, a checklist to read.
 * The skill names its directory when it is loaded, so those files are one
 * read away.
 *
 * <p>Nothing here fails a turn: a file that cannot be read, or whose name no
 * model could type, is logged and skipped. A skill that does not load is a
 * skill the agent does not have, which is the state it was in before the
 * file existed.
 */
public final class DirectorySkillResolver implements SkillResolver {

    private static final Logger log = LoggerFactory.getLogger(DirectorySkillResolver.class);

    /** The file a skill directory is known by. */
    public static final String SKILL_FILE = "SKILL.md";

    private static final String SUFFIX = ".md";

    /** Past this the file is a document, not a skill, and is not read at all. */
    static final int MAX_CHARS = 200_000;

    private final Path directory;

    /** @param directory where the skills are; {@code null}, absent or unreadable is no skills */
    public DirectorySkillResolver(Path directory) {
        this.directory = directory;
    }

    /** Every skill in the directory, in name order. */
    @Override
    public List<SkillDefinition> all() {
        if (directory == null || !Files.isDirectory(directory)) return List.of();
        List<SkillDefinition> found = new ArrayList<>();
        try (Stream<Path> entries = Files.list(directory)) {
            entries.sorted().forEach(entry -> read(entry).ifPresent(found::add));
        } catch (IOException | RuntimeException e) {
            log.debug("Skills in {} could not be listed: {}", directory, e.toString());
            return List.of();
        }
        return List.copyOf(found);
    }

    /** One entry: a directory holding a {@link #SKILL_FILE}, or a {@code .md} file on its own. */
    private static Optional<SkillDefinition> read(Path entry) {
        if (Files.isDirectory(entry)) {
            Path file = entry.resolve(SKILL_FILE);
            return Files.isRegularFile(file)
                    ? parse(file, entry.getFileName().toString(), entry)
                    : Optional.empty();
        }
        String fileName = entry.getFileName().toString();
        if (!fileName.toLowerCase(Locale.ROOT).endsWith(SUFFIX)) return Optional.empty();
        return parse(entry, fileName.substring(0, fileName.length() - SUFFIX.length()), entry.getParent());
    }

    private static Optional<SkillDefinition> parse(Path file, String fallbackName, Path skillDirectory) {
        try {
            if (Files.size(file) > MAX_CHARS) {
                log.info("Skill {} is too large to read ({} characters at most)", file, MAX_CHARS);
                return Optional.empty();
            }
            Optional<SkillDefinition> skill = SkillDefinition.fromMarkdown(fallbackName, Files.readString(file),
                    skillDirectory == null ? null : skillDirectory.toAbsolutePath().toString());
            if (skill.isEmpty()) {
                log.info("Skill {} was skipped: it has no instructions, or a name that is not "
                        + "lower-case letters, digits and dashes", file);
            }
            return skill;
        } catch (IOException | RuntimeException e) {
            log.info("Skill {} could not be read: {}", file, e.toString());
            return Optional.empty();
        }
    }
}
