package ai.mindconnect.agent.command;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;

import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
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

    RuntimeOpener(ModelSource model) {
        this.model = model;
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
     * The local harness's runtime on the management's file stores. Switched off for a process that
     * lives for one command: the tools' providers are bound when a tool is used, not at the start,
     * and no title is generated in the background, since the end of the process would cut its
     * model call off and the next process would start it again. An approval has no time limit: a
     * script answers it when it answers, and no limit task is queued. A command that runs no turn
     * runs no workers either: work an earlier call handed back stays queued for the next call that
     * runs turns, instead of being started here and cut off as the command ends.
     */
    private ManagementRuntime build(Path home, boolean turn) {
        ManagementRuntimeBuilder builder = new ManagementRuntimeBuilder()
                .dataDirectory(home.resolve("data"))
                .instructionFiles(home)
                .skillFiles(home.resolve("skills"))
                .settingsFiles(home)
                .projectAgents()
                .userAgents(home.resolve("agents"))
                // What cannot be taken back by reading again asks first.
                .permissionRule(PermissionRule.ask("file_write"), PermissionRule.ask("file_edit"),
                        PermissionRule.ask("bash"))
                .setting(PermissionPlugin.APPROVAL_TIME_LIMIT, PermissionPlugin.NO_APPROVAL_TIME_LIMIT)
                .setting(ToolRegistryPlugin.WARM_UP_AT_START, false)
                .setting(TaskQueuePlugin.RUN_WORKERS, turn)
                .without(SessionTitleGeneratorPlugin.class);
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
