package ai.mindconnect.demo.loop.simple;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Where the demos find the OpenAI key: {@code OPENAI_API_KEY} in the environment,
 * or else in {@code mc.env} in a directory above the working directory, so a demo
 * runs from the repository without setting anything by hand.
 */
final class OpenAiKey {

    private OpenAiKey() {
    }

    /** Stops the program when neither has a key. */
    static String find() {
        String key = System.getenv("OPENAI_API_KEY");
        if (key != null && !key.isBlank()) return key;
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            Optional<String> fromFile = keyIn(dir.resolve("mc.env"));
            if (fromFile.isPresent()) return fromFile.get();
        }
        System.err.println("Put OPENAI_API_KEY into mc.env or the environment to run this demo.");
        System.exit(1);
        return null;
    }

    private static Optional<String> keyIn(Path file) {
        if (!Files.isRegularFile(file)) return Optional.empty();
        try {
            return Files.readAllLines(file).stream()
                    .map(String::strip)
                    .filter(line -> line.startsWith("OPENAI_API_KEY="))
                    .map(line -> line.substring("OPENAI_API_KEY=".length()).replaceAll("^\"|\"$", ""))
                    .filter(value -> !value.isBlank())
                    .findFirst();
        } catch (IOException e) {
            return Optional.empty();
        }
    }
}
