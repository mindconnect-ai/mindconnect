package ai.mindconnect.agent.command;

import java.io.PrintStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.jackson.JsonMapperFactory;

/**
 * One call of {@code mc}: reads the call, builds the runtime, runs the command, prints its result
 * and returns the exit code. The runtime is closed before the call returns, whatever happened.
 */
final class CommandLine {

    private static final List<String> HELP = List.of("help", "--help", "-h");

    private final ModelSource model;
    private final Map<String, String> environment;
    private final Path workingDirectory;
    private final PrintStream out;
    private final PrintStream err;

    CommandLine(ModelSource model, Map<String, String> environment, Path workingDirectory, PrintStream out,
                PrintStream err) {
        this.model = model;
        this.environment = environment;
        this.workingDirectory = workingDirectory;
        this.out = out;
        this.err = err;
    }

    int run(String... args) {
        try {
            GlobalOptions options = GlobalOptions.read(args, environment, workingDirectory);
            if (options.rest().size() == 1 && HELP.contains(options.rest().getFirst())) {
                out.print(CommandTable.usage());
                return ExitCode.DONE.value();
            }
            CommandTable.Entry entry = CommandTable.find(options.rest()).orElseThrow(() -> CommandException.wrongCall(
                    options.rest().isEmpty() ? "No command" : "Unknown command: " + String.join(" ", options.rest())));
            Command command = entry.reader().apply(new Arguments(
                    options.rest().subList(entry.words().size(), options.rest().size())));
            RuntimeOpener opener = new RuntimeOpener(model, options.approvalTimeLimit());
            try (LocalManagementRuntime runtime = opener.open(options.home(), options.lockWait(), command.runsTurn())) {
                CommandResult result = command.execute(new CommandContext(runtime, opener.registry(), opener.defaultModel(),
                        options.home(), workingDirectory,
                        options.json(), out, options.backgroundWait()));
                print(result, options.json());
                if (result.problem() != null) {
                    err.println("mc: " + result.problem());
                }
                return result.exitCode().value();
            }
        } catch (CommandException e) {
            err.println("mc: " + e.getMessage());
            if (e.showsUsage()) {
                err.print(CommandTable.usage());
            }
            return e.exitCode().value();
        } catch (RuntimeException e) {
            err.println("mc: " + e.getMessage());
            return ExitCode.FAILED.value();
        }
    }

    private void print(CommandResult result, boolean json) {
        if (json) {
            out.println(write(result.json()));
        } else if (!result.text().isEmpty()) {
            out.println(result.text());
        }
        out.flush();
    }

    private static String write(Object value) {
        ObjectMapper mapper = new JsonMapperFactory(List.of()).create();
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot write the result as JSON", e);
        }
    }
}
