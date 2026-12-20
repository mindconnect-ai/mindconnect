package ai.mindconnect.agent.command;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;

import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.filerepo.FileRepoException;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskQueueException;

/**
 * Builds the runtime of one call over the home and takes the data directory for it before the
 * command does anything. The stores lock their directories on first use — the namespace's
 * partition, the system partition, the task queue — and fail at once when another process holds
 * one; taken here, every lock is held before the command starts, so no command fails halfway
 * because a lock was taken late. With a wait the call tries again until it is over.
 *
 * <p>One opener opens one runtime, and keeps the {@link #registry} that runtime is installed in.
 */
final class RuntimeOpener {

    private static final Duration RETRY_PAUSE = Duration.ofMillis(200);

    private final ModelSource model;
    private final Duration approvalTimeLimit;
    private PluginRegistry registry;
    private String defaultModel;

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
    LocalManagementRuntime open(Path home, Duration wait, boolean turn) {
        Instant deadline = Instant.now().plus(wait);
        while (true) {
            try {
                registry = new DefaultPluginRegistry();     // a fresh one each try: a failed build leaves its plugins in it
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
     * The registry of the runtime {@link #open} returned, which a command asks for the services
     * the runtime has no verb for.
     */
    PluginRegistry registry() {
        return registry;
    }

    /** The config of the runtime {@link #open} returned that an agent runs on when its file names none. */
    String defaultModel() {
        return defaultModel;
    }

    /**
     * A process that lives for one command: tools bind lazily and no title is generated in the
     * background, since the end of the process would cut those off; workers run only for a command
     * that runs a turn, so queued work is not started and cut off; approvals wait as long as the call
     * says, because a later process answers them.
     */
    private LocalManagementRuntime build(Path home, boolean turn) {
        ManagementRuntimeBuilder builder = new ManagementRuntimeBuilder()
                .registry(registry)
                .home(home)
                .setting(PermissionPlugin.APPROVAL_TIME_LIMIT, approvalTimeLimit)
                .setting(ToolRegistryPlugin.WARM_UP_AT_START, false)
                .setting(TaskQueuePlugin.RUN_WORKERS, turn)
                // A turn waiting for an approval is answered by a later call: the queue keeps it on files.
                .setting(InstallationSetting.TASK_QUEUE_PERSISTENCE, InstallationSetting.FILE)
                // Stored agents' instructions are Pebble templates: mc-agent-loop-pebble on the class path renders them.
                .without(SessionTitleGeneratorPlugin.class);
        defaultModel = model.configure(builder, home, turn);
        return builder.build();
    }

    /** Uses every store the commands use and the start did not once, which takes its lock; closes the runtime when one is held elsewhere. */
    private LocalManagementRuntime claimed(LocalManagementRuntime runtime) {
        try {
            runtime.in(Scope.local()).sessionManagement().getSessions(SessionSpec.LOCAL_USER);
            runtime.namespaceService().getNamespaces();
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
