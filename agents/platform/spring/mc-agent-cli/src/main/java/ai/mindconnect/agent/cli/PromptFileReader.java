package ai.mindconnect.agent.cli;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;

import ai.mindconnect.agent.loop.domain.FrontMatter;

/**
 * Reads the prompt files of the user and of a project: {@code commands/*.md} in the home, and
 * {@code .mindconnect/commands/*.md} in a session's working directory. Two files of one name are one
 * command, and the project's wins, as with skills. Read anew each time, so a file written while the
 * CLI runs is there at the next prompt.
 */
final class PromptFileReader {

    private static final String SUFFIX = ".md";

    private final Path userDirectory;

    /** @param userDirectory the user's own prompt files, {@code commands} in the home */
    PromptFileReader(Path userDirectory) {
        this.userDirectory = userDirectory;
    }

    /** The prompt files that hold in a session working in {@code workingDirectory}, by name. */
    Collection<PromptFile> read(Optional<Path> workingDirectory) {
        Map<String, PromptFile> byName = new TreeMap<>();
        readInto(byName, userDirectory);
        workingDirectory.ifPresent(directory -> readInto(byName, directory.resolve(".mindconnect").resolve("commands")));
        return byName.values();
    }

    private static void readInto(Map<String, PromptFile> byName, Path directory) {
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (Stream<Path> files = Files.list(directory)) {
            files.filter(file -> file.getFileName().toString().endsWith(SUFFIX) && Files.isRegularFile(file))
                    .map(PromptFileReader::promptFile)
                    .forEach(prompt -> byName.put(prompt.name(), prompt));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the prompt files in " + directory, e);
        }
    }

    private static PromptFile promptFile(Path file) {
        try {
            String fileName = file.getFileName().toString();
            FrontMatter.Parsed parsed = FrontMatter.parse(Files.readString(file, StandardCharsets.UTF_8));
            String description = parsed.fields().getOrDefault("description", "send " + fileName);
            return new PromptFile("/" + fileName.substring(0, fileName.length() - SUFFIX.length()), description, parsed.body());
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the prompt file " + file, e);
        }
    }
}
