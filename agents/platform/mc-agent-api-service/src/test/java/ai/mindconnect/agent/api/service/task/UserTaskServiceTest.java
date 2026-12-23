package ai.mindconnect.agent.api.service.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskStatus;
import ai.mindconnect.taskqueue.TaskSubmission;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The queue serves every user and namespace; a caller reads, follows and cancels only the tool calls
 * and turns that were submitted by them in the namespace they are in.
 */
class UserTaskServiceTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId ALICE = UserId.of("alice@acme.example");
    private static final UserId BOB = UserId.of("bob@acme.example");

    private final LocalTaskQueue queue = new LocalTaskQueue(new InMemoryTaskStore());
    private final ManagementRuntime runtime = mock(ManagementRuntime.class);
    private final CountDownLatch release = new CountDownLatch(1);
    private UserTaskService tasks;

    @BeforeEach
    void setUp() {
        when(runtime.get(TaskQueue.class)).thenReturn(queue);
        actAs(ALICE, ACME);
        queue.register("tool-call", context -> {
            release.await();
            return TaskOutcome.done("done");
        });
        tasks = new UserTaskService(runtime);
    }

    @AfterEach
    void tearDown() {
        release.countDown();
        queue.close();
    }

    private void actAs(UserId user, Namespace namespace) {
        when(runtime.scope()).thenReturn(Scope.of(namespace, user));
    }

    private String toolCallOf(UserId user, Namespace namespace) {
        return queue.submit(TaskSubmission.of("tool-call", Map.of("namespace", namespace.value(),
                "user", user.value(), "sessionId", "s-1", "toolName", "web_search")));
    }

    @Test
    void aCallerReadsTheirOwnTasksOfTheirNamespaceOnly() {
        String own = toolCallOf(ALICE, ACME);
        toolCallOf(BOB, ACME);
        toolCallOf(ALICE, new Namespace("other"));

        List<TaskView> listed = tasks.getTasks(true);

        assertThat(listed).extracting(TaskView::id).containsExactly(own);
        assertThat(listed.get(0).kind()).isEqualTo("tool_call");
        assertThat(listed.get(0).toolName()).isEqualTo("web_search");
        assertThat(listed.get(0).sessionId()).isEqualTo("s-1");
    }

    @Test
    void anotherUsersTaskIsLikeAMissingOne() {
        String bobs = toolCallOf(BOB, ACME);

        assertThatThrownBy(() -> tasks.getTask(bobs)).isInstanceOf(RequestRefusedException.class);
        assertThatThrownBy(() -> tasks.cancel(bobs)).isInstanceOf(RequestRefusedException.class);
        assertThatThrownBy(() -> tasks.getTask("none")).isInstanceOf(RequestRefusedException.class);
        assertThat(queue.get(bobs).orElseThrow().cancelRequested()).isFalse();
    }

    @Test
    void cancellingAnOwnTaskEndsItAndAnEndedTaskShowsOnlyWhenAskedFor() throws Exception {
        String own = toolCallOf(ALICE, ACME);

        tasks.cancel(own);
        release.countDown();

        assertThat(queue.await(own, Duration.ofSeconds(10)).status()).isEqualTo(TaskStatus.CANCELLED);
        assertThat(tasks.getTask(own).status()).isEqualTo("cancelled");
        assertThat(tasks.getTasks(true)).isEmpty();
        assertThat(tasks.getTasks(false)).extracting(TaskView::id).containsExactly(own);
    }

    @Test
    void aFollowerHearsTheLifeOfTheirOwnTasksInTheQueuesOwnWords() throws Exception {
        List<TaskEvent> heard = new CopyOnWriteArrayList<>();
        try (var following = tasks.follow(heard::add)) {
            toolCallOf(BOB, ACME);
            String own = toolCallOf(ALICE, ACME);
            release.countDown();
            queue.await(own, Duration.ofSeconds(10));

            long deadline = System.currentTimeMillis() + 10_000;
            while (heard.stream().noneMatch(event -> event.type().equals("task_terminal"))
                    && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }

            assertThat(heard).extracting(TaskEvent::taskId).containsOnly(own);
            assertThat(heard).extracting(TaskEvent::type)
                    .containsSubsequence("task_submitted", "task_started", "task_terminal");
            assertThat(heard.get(heard.size() - 1).status()).isEqualTo("completed");
            assertThat(heard.get(0).sessionId()).isEqualTo("s-1");
        }
    }
}
