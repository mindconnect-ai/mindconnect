package ai.mindconnect.agent.quarkus.admin.app;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The workflow screens in the application: mounted in the admin layout over the seeded workflows of the
 * configured namespace, and a streamed run works for the caller on a thread of its own.
 */
@QuarkusTest
class WorkflowScreensTest {

    @TestHTTPResource
    URI base;

    @Inject
    WorkflowRunScopeRecorder workflowRunScopeRecorder;

    private final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

    private HttpResponse<String> get(String path, String accept) throws Exception {
        return client.send(HttpRequest.newBuilder(base.resolve(path)).header("Accept", accept)
                .timeout(Duration.ofSeconds(30)).build(), BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String json) throws Exception {
        return client.send(HttpRequest.newBuilder(base.resolve(path))
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .timeout(Duration.ofSeconds(30)).POST(BodyPublishers.ofString(json)).build(), BodyHandlers.ofString());
    }

    @Test
    void the_list_shows_the_seeded_workflows_inside_the_admin_layout() throws Exception {
        var list = get("/workflow-admin", "application/json");

        assertThat(list.statusCode()).isEqualTo(200);
        assertThat(list.headers().firstValue("X-Mindconnect-Namespace")).hasValue("local");
        assertThat(list.body()).contains("\"id\":\"admin-layout\"", "hello", "word-to-markdown", "\"id\":\"access\"");
        assertThat(get("/workflow-admin/hello", "application/json").body())
                .contains("\"id\":\"admin-layout\"", "/admin/access/workflows/hello");
        assertThat(get("/workflow-admin", "text/html").body()).contains("<title>Mindconnect Agent Runtime</title>");
    }

    @Test
    void a_workflow_is_created_and_gets_a_step_of_the_agents_area() throws Exception {
        var created = post("/workflow-admin/create", "{\"name\":\"invoices\"}");

        assertThat(created.statusCode()).isEqualTo(200);
        assertThat(created.body()).contains("\"navigate\":\"/workflow-admin/invoices\"");
        assertThat(get("/workflow-admin", "application/json").body()).contains("invoices");
        assertThat(get("/workflow-admin/invoices/add/root", "application/json").body()).contains("agentcall", "toolcall");
    }

    @Test
    void a_streamed_run_works_in_the_callers_namespace_for_the_caller_on_its_own_thread() throws Exception {
        var livePage = post("/workflow-admin/hello/run/start", "{\"name\":\"Quarkus\",\"__persist\":true}");
        Matcher stream = Pattern.compile("/workflow-admin/hello/run/live/[0-9a-f]{12}/stream").matcher(livePage.body());
        assertThat(stream.find()).as("the live page names its stream: %s", livePage.body()).isTrue();

        var events = get(stream.group(), "text/event-stream");

        assertThat(events.statusCode()).isEqualTo(200);
        assertThat(events.headers().firstValue("Content-Type").orElse("")).startsWith("text/event-stream");
        assertThat(events.body()).contains("event: patch", "Success", "Hello Quarkus!");
        String lastEvent = events.body().strip().substring(events.body().strip().lastIndexOf("event: patch"));
        assertThat(lastEvent).as("the stream ends with the outcome in place of its target: the page is not left listening")
                .contains("\"op\":\"REPLACE\",\"targetId\":\"wf-run-live-", "\"id\":\"run:hello\"", "Success");
        assertThat(workflowRunScopeRecorder.runThreads()).isNotEmpty().allSatisfy(run -> {
            assertThat(run.thread()).as("a thread of the run's own, not the request's").startsWith("VirtualThread");
            assertThat(run.namespace()).isEqualTo("local");
            assertThat(run.user()).isEqualTo("mc_user");
        });
        assertThat(get("/workflow-admin/hello", "application/json").body()).as("the kept run is in the history")
                .contains("/workflow-admin/hello/instance/");
    }

    @Test
    void a_streamed_run_that_fails_ends_its_stream_with_the_failure_in_place_of_its_target() throws Exception {
        var halted = post("/workflow-admin/approval/run/start", "{\"__persist\":true}");
        Matcher firstStream = Pattern.compile("/workflow-admin/approval/run/live/[0-9a-f]{12}/stream").matcher(halted.body());
        assertThat(firstStream.find()).isTrue();
        get(firstStream.group(), "text/event-stream");
        Matcher instance = Pattern.compile("/workflow-admin/approval/instance/[0-9a-f-]{36}")
                .matcher(get("/workflow-admin/approval", "application/json").body());
        assertThat(instance.find()).as("the halted run is in the history").isTrue();
        var livePage = post(instance.group() + "/resume/start", "{\"approver\":\"mc_user\",\"verdict\":\"approve\"}");
        Matcher stream = Pattern.compile("/workflow-admin/approval/run/live/[0-9a-f]{12}/stream").matcher(livePage.body());
        assertThat(stream.find()).as("the live page names its stream: %s", livePage.body()).isTrue();
        post(instance.group() + "/delete", "{}");

        var events = get(stream.group(), "text/event-stream");

        String lastEvent = events.body().strip().substring(events.body().strip().lastIndexOf("event: patch"));
        assertThat(lastEvent).as("a failure ends the stream as an outcome does: the page is not left listening")
                .contains("\"op\":\"REPLACE\",\"targetId\":\"wf-run-live-", "\"node\":{\"type\":\"stack\",\"id\":\"run:approval\"",
                        "Workflow run failed", "No suspended run");
    }

    @Test
    void an_unknown_workflow_step_or_run_is_not_found() throws Exception {
        assertThat(get("/workflow-admin/no-such-workflow", "application/json").statusCode()).isEqualTo(404);
        assertThat(get("/workflow-admin/hello/step/no-such-step", "application/json").statusCode()).isEqualTo(404);
        assertThat(get("/workflow-admin/hello/run/live/gone/stream", "text/event-stream").statusCode()).isEqualTo(404);
    }
}
