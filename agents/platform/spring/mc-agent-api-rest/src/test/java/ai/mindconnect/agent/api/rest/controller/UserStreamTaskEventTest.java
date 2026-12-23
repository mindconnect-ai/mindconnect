package ai.mindconnect.agent.api.rest.controller;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.BOB;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.config.HostJson;
import ai.mindconnect.agent.api.service.task.UserTaskService;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskSubmission;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** The user stream frames the life of the caller's tasks once the client asks for it, and only then. */
class UserStreamTaskEventTest {

    @TempDir
    Path dir;

    private ApiRuntime api;
    private TaskQueue queue;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        api = new ApiRuntime(dir);
        queue = api.runtime.get(TaskQueue.class);
        mvc = api.mvc(new SessionApiController(api.runtime, new SessionSse(api.runtime,
                new TurnFrameStream(api.registry), new UserTaskService(api.runtime), HostJson.MAPPER)));
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    /** A task that ends at once: nothing serves its kind of work. */
    private String endedTaskOf(UserId user) throws Exception {
        String id = queue.submit(TaskSubmission.of("tool-call", Map.of("namespace", ApiRuntime.ACME.value(),
                "user", user.value(), "sessionId", "s-1", "toolName", "web_search")));
        queue.await(id, Duration.ofSeconds(10));
        return id;
    }

    @Test
    void theUserStreamFramesTheCallersTasksOnlyWhenAskedFor() throws Exception {
        api.actAs(ALICE);
        MvcResult plain = mvc.perform(get("/api/users/me/stream")).andExpect(request().asyncStarted()).andReturn();
        MvcResult withTasks = mvc.perform(get("/api/users/me/stream").param("tasks", "true"))
                .andExpect(request().asyncStarted()).andReturn();

        endedTaskOf(BOB);
        String alices = endedTaskOf(ALICE);

        long deadline = System.currentTimeMillis() + 10_000;
        while (!withTasks.getResponse().getContentAsString().contains("task_terminal")
                && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
        String framed = withTasks.getResponse().getContentAsString();
        assertThat(framed).contains("\"type\":\"task_submitted\",\"taskId\":\"" + alices + "\"")
                .contains("\"type\":\"task_terminal\"").contains("\"sessionId\":\"s-1\"");
        assertThat(framed.split("task_submitted", -1)).hasSize(2);
        assertThat(plain.getResponse().getContentAsString()).doesNotContain("task_");
    }
}
