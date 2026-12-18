package ai.mindconnect.agent.command;

import java.nio.file.Path;

import ai.mindconnect.common.env.EnvVarResolver;

/**
 * {@code mc}: one command per process, a result on stdout and an exit code a script branches on;
 * {@code mc help} lists the commands. The model is the home's ({@link ConfiguredModel}). The exit
 * ends whatever threads a library left running once the runtime is closed.
 */
public final class CommandApplication {

    private CommandApplication() {
    }

    public static void main(String[] args) {
        int exitCode = new CommandLine(new ConfiguredModel(EnvVarResolver.system()), System.getenv(),
                Path.of("").toAbsolutePath(), System.out, System.err).run(args);
        System.exit(exitCode);
    }
}
