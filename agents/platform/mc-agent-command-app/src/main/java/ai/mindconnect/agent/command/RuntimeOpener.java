package ai.mindconnect.agent.command;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;

import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.loop.adapter.pebble.PebblePromptRenderer;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.filerepo.FileRepoException;
import ai.mindconnect.taskqueue.TaskQueueException;

/**
 * Builds the runtime of one call over the home and takes the data directory for it before the
 * command does anything. The stores lock their directories on first use — the namespace's
 * partition, the system partition, the task queue — and fail at once when another process holds
 * one; taken here, every lock is held before the command starts, so no command fails halfway
 * because a lock was taken late. With a wait the call tries again until it is over.
 */
final class RuntimeOpener {

    private static final Duration RETRY_PAUSE = Duration.ofMillis(200);

    private final ModelSource model;
    private final Duration approvalTimeLimit;

    /** @param approvalTimeLimit how long an approval waits for an answer, see {@link GlobalOptions#APPROVAL_TIME_LIMIT} */
    RuntimeOpener(ModelSource model, Duration approvalTimeLimit) {
        this.model = model;
        this.approvalTimeLimit = approvalTimeLimit;
    }

    /**
     * @param turn whether the command may start a turn; only then does the runtime run the work on
     *             its queue
     * @throws CommandException with {@link ExitCode#IN_USE} when the data directory is still held by
     *                          another process once {@code wait} is over
     */
    ManagementRuntime open(Path home, Duration wait, boolean turn) {
        Instant deadline = Instant.now().plus(wait);
        while (true) {
            try {
                return claimed(build(home, turn));
            } catch (FileRepoException | TaskQueueException inUse) {
                if (!Instant.now().isBefore(deadline)) {
                    throw CommandException.of(ExitCode.IN_USE, "The data directory " + home.resolve("data")
                            + " is in use by another process (--wait SECONDS waits for it): " + inUse.getMessage());
                }
                pause();
            }
        }
    }

    /**
     * The runtime of the home's directories on the management's file stores. Switched off for a process that
     * lives for one command: the tools' providers are bound when a tool is used, not at the start,
     * and no title is generated in the background, since the end of the process would cut its
     * model call off and the next process would start it again. An approval waits as long as the call
     * says, seven days unless {@code MC_APPROVAL_TIME_LIMIT} says otherwise: a script answers it when it
     * answers, in a later process. A command that runs no turn
     * runs no workers either: work an earlier call handed back stays queued for the next call that
     * runs turns, instead of being started here and cut off as the command ends. What cannot be taken
     * back by reading again asks first without a rule here: the file and bash tools say they change
     * things, and an {@code allow} in the user's {@code settings.json} lets them run — an ask rule given
     * here would hold against that allow.
     */
    private ManagementRuntime build(Path home, boolean turn) {
        ManagementRuntimeBuilder builder = new ManagementRuntimeBuilder()
                .home(home)
                .setting(PermissionPlugin.APPROVAL_TIME_LIMIT, approvalTimeLimit)
                .setting(ToolRegistryPlugin.WARM_UP_AT_START, false)
                .setting(TaskQueuePlugin.RUN_WORKERS, turn)
                .without(SessionTitleGeneratorPlugin.class)
                // Stored agents write their instructions as Pebble templates, as the Spring apps render them.
                .promptRenderer(new PebblePromptRenderer());
        model.configure(builder, home, turn);
        return builder.build();
    }

    /** Uses every store the commands use once, which takes its lock; closes the runtime when one is held elsewhere. */
    private static ManagementRuntime claimed(ManagementRuntime runtime) {
        try {
            runtime.sessionRuntime().turnService();
            runtime.sessionManagement().list(SessionSpec.LOCAL_USER);
            runtime.namespaceService().all();
            return runtime;
        } catch (RuntimeException e) {
            runtime.close();
            throw e;
        }
    }

    private static void pause() {
        try {
            Thread.sleep(RETRY_PAUSE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the data directory", e);
        }
    }
}
