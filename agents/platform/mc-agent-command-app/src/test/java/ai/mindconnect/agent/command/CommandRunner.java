package ai.mindconnect.agent.command;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Runs {@code mc} as a script does — one call per "process": each call builds its runtime over the
 * home, runs the command, closes the runtime, and is done; what is left between two calls is on the
 * files. The calls go through the entry {@code main} goes through, with the test's model.
 */
final class CommandRunner {

    /** What one call printed and ended with. */
    record Outcome(int exitCode, String out, String err) {

        JsonNode json() {
            try {
                return new ObjectMapper().readTree(out);
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Not JSON: " + out, e);
            }
        }
    }

    private final Path home;
    private final Path workingDirectory;
    private final ModelSource model;
    private Map<String, String> environment = Map.of();

    CommandRunner(Path home, Path workingDirectory, ModelSource model) {
        this.home = home;
        this.workingDirectory = workingDirectory;
        this.model = model;
    }

    /** With a scripted model, which is ready for any call. */
    static CommandRunner scripted(Path home, Path workingDirectory, ScriptedModel model) {
        return new CommandRunner(home, workingDirectory, (builder, any, turn) -> {
            builder.modelGateway(model);
            return "scripted";
        });
    }

    /** The calls from here on with these environment variables, as a shell that exported them. */
    CommandRunner withEnvironment(Map<String, String> variables) {
        environment = Map.copyOf(variables);
        return this;
    }

    Outcome run(String... args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        List<String> call = new ArrayList<>(List.of("--home", home.toString()));
        call.addAll(List.of(args));
        int exitCode = new CommandLine(model, environment, workingDirectory, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8)).run(call.toArray(String[]::new));
        return new Outcome(exitCode, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    /** {@code mc session open} with these arguments; the new session's id. */
    String open(String... args) {
        List<String> call = new ArrayList<>(List.of("session", "open"));
        call.addAll(List.of(args));
        Outcome opened = run(call.toArray(String[]::new));
        if (opened.exitCode() != 0) {
            throw new IllegalStateException("session open failed: " + opened);
        }
        return opened.out().strip();
    }
}
