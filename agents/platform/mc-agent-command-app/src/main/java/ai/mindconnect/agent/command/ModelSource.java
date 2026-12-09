package ai.mindconnect.agent.command;

import java.nio.file.Path;

import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;

/**
 * Where the turns' model comes from: the configs in the home for the program ({@link ConfiguredModel}),
 * a script the test speaks for in a test. The one part of the runtime a call builds that differs.
 */
@FunctionalInterface
interface ModelSource {

    /**
     * Gives {@code builder} its model.
     *
     * @param turn whether the call may start a turn; a model that cannot be reached then is refused
     *             before the runtime is built
     * @return the config an agent runs on when its file names none, the built-in agent's
     * @throws CommandException with {@link ExitCode#WRONG_CALL} for a model that is not configured
     */
    String configure(ManagementRuntimeBuilder builder, Path home, boolean turn);
}
