package ai.mindconnect.agent.session.directory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.ToolInvocation;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.hook.AfterHook;
import ai.mindconnect.plugin.hook.BeforeHook;
import ai.mindconnect.plugin.hook.BeforeOutcome;

/**
 * Runs the shell commands the user's {@code settings.json} names under {@code hooks} around a tool
 * call: {@code preToolUse} before it, where a command that fails keeps the call from running, and
 * {@code postToolUse} after it, where a command that fails is told to the model with the result — a
 * formatter, a linter, a check the user wants on every edit without asking the agent for it.
 *
 * <p>Only the user's file is read. A project's file names no hooks that count: a cloned repository
 * must not be able to run a command by being opened.
 *
 * <p>It stands after the hooks at the default order, so a call that waits for an approval has not
 * run a command yet. The command gets the call as JSON on its input and runs in the session's
 * working directory.
 */
final class ToolCommandHook implements BeforeHook<ToolInvocation, ToolOutput>, AfterHook<ToolInvocation, ToolOutput>, Ordered {

    static final String BEFORE = "preToolUse";
    static final String AFTER = "postToolUse";
    private static final long PATIENCE_SECONDS = 60;
    /** What a command printed is for the model to read, not to fill its context. */
    private static final int OUTPUT_LENGTH = 4000;

    /** How a command ended: its exit code, or -1 when it did not end in time, and what it printed. */
    private record Outcome(int exitCode, String output) { }

    private final Path userFile;
    private final Supplier<ObjectMapper> json;

    ToolCommandHook(Path userFile, Supplier<ObjectMapper> json) {
        this.userFile = userFile;
        this.json = json;
    }

    @Override
    public int order() {
        return Ordered.LAST;
    }

    @Override
    public BeforeOutcome<ToolInvocation, ToolOutput> before(ToolInvocation invocation) {
        for (CommandHook hook : hooks(BEFORE, invocation.call())) {
            Outcome outcome = run(hook, invocation, input(BEFORE, invocation, Optional.empty()));
            if (outcome.exitCode() != 0) {
                return BeforeOutcome.stop(ToolOutput.failed("Error: " + invocation.call().toolName()
                        + " was not run: " + failure(BEFORE, hook, outcome)));
            }
        }
        return BeforeOutcome.proceed(invocation);
    }

    @Override
    public ToolOutput after(ToolInvocation invocation, ToolOutput result) {
        if (!(result instanceof ToolOutput.Completed completed)) {
            return result;
        }
        StringBuilder text = new StringBuilder(completed.text());
        for (CommandHook hook : hooks(AFTER, invocation.call())) {
            Outcome outcome = run(hook, invocation, input(AFTER, invocation, Optional.of(completed.text())));
            if (outcome.exitCode() != 0) {
                text.append("\n\n[").append(failure(AFTER, hook, outcome)).append("]");
            }
        }
        return new ToolOutput.Completed(text.toString(), completed.failed());
    }

    private List<CommandHook> hooks(String event, ToolCall call) {
        return SettingsFile.read(userFile, json.get()).hooks(event).stream()
                .filter(hook -> hook.covers(call.tool())).toList();
    }

    private static String failure(String event, CommandHook hook, Outcome outcome) {
        String how = outcome.exitCode() < 0 ? "did not end within " + PATIENCE_SECONDS + " seconds"
                : "failed with exit code " + outcome.exitCode();
        return "the " + event + " hook `" + hook.command() + "` " + how
                + (outcome.output().isBlank() ? "" : ":\n" + outcome.output().strip());
    }

    /** What the command reads on its input: the call, and after it what came back. */
    private String input(String event, ToolInvocation invocation, Optional<String> result) {
        Session session = invocation.context().session();
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("event", event);
        input.put("tool", invocation.call().tool());
        input.put("arguments", invocation.call().arguments());
        result.ifPresent(text -> input.put("result", text));
        input.put("sessionId", session.id().value());
        session.directories().workingDirectory().ifPresent(directory -> input.put("workingDirectory", directory.toString()));
        try {
            return json.get().writeValueAsString(input);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot write the input of a " + event + " hook", e);
        }
    }

    /** Input and output go through files, so a command that reads or prints nothing cannot stall on a full pipe. */
    private Outcome run(CommandHook hook, ToolInvocation invocation, String input) {
        boolean windows = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
        Path in = null;
        Path out = null;
        try {
            in = Files.writeString(Files.createTempFile("mindconnect-hook-", ".json"), input, StandardCharsets.UTF_8);
            out = Files.createTempFile("mindconnect-hook-", ".out");
            ProcessBuilder builder = new ProcessBuilder(windows ? List.of("cmd", "/c", hook.command())
                    : List.of("sh", "-c", hook.command()))
                    .redirectErrorStream(true).redirectInput(in.toFile()).redirectOutput(out.toFile());
            invocation.context().session().directories().workingDirectory()
                    .filter(Files::isDirectory).ifPresent(directory -> builder.directory(directory.toFile()));
            Process process = builder.start();
            boolean ended = process.waitFor(PATIENCE_SECONDS, TimeUnit.SECONDS);
            if (!ended) {
                process.destroyForcibly();
            }
            String printed = Files.readString(out, StandardCharsets.UTF_8);
            return new Outcome(ended ? process.exitValue() : -1,
                    printed.length() <= OUTPUT_LENGTH ? printed : printed.substring(0, OUTPUT_LENGTH) + "…");
        } catch (IOException e) {
            return new Outcome(127, "the command could not be run: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Outcome(-1, "");
        } finally {
            delete(in);
            delete(out);
        }
    }

    private static void delete(Path file) {
        if (file != null) {
            file.toFile().delete();
        }
    }
}
