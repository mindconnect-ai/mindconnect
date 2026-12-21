package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.endpoint.UiEventSink;
import ai.mindconnect.ui.endpoint.UiResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The workflow screens answer on a router alone, at the addresses the Spring controller had: every route is there,
 * what is gone is answered as not found, and a streamed run starts with its page's stream and ends it.
 */
class WorkflowAdminUiRouteTest {

    @TempDir
    Path directory;

    private WorkflowAdminUiFixture screens;

    @BeforeEach
    void mount() {
        screens = new WorkflowAdminUiFixture(directory, null);
        screens.save("payroll");
    }

    @AfterEach
    void close() {
        screens.close();
    }

    @Test
    void the_routes_are_the_ones_the_controller_served() {
        assertThat(screens.router.routes().stream().map(route -> route.method() + " " + route.path()))
                .containsExactlyInAnyOrder(
                        "GET /workflow-admin",
                        "POST /workflow-admin/search",
                        "GET /workflow-admin/new",
                        "POST /workflow-admin/create",
                        "POST /workflow-admin/{wf}/delete",
                        "POST /workflow-admin/close-dialog",
                        "POST /workflow-admin/{wf}/close-dialog",
                        "GET /workflow-admin/{wf}",
                        "GET /workflow-admin/{wf}/step/{ref}",
                        "GET /workflow-admin/{wf}/step/{ref}/edit",
                        "GET /workflow-admin/{wf}/step/{ref}/json",
                        "POST /workflow-admin/{wf}/step/{ref}/json",
                        "POST /workflow-admin/{wf}/step/{ref}/save",
                        "POST /workflow-admin/{wf}/step/{ref}/delete",
                        "GET /workflow-admin/{wf}/add/{container}",
                        "POST /workflow-admin/{wf}/add/{container}",
                        "GET /workflow-admin/{wf}/params/new",
                        "GET /workflow-admin/{wf}/params/{name}/edit",
                        "POST /workflow-admin/{wf}/params/create",
                        "POST /workflow-admin/{wf}/params/{name}/save",
                        "POST /workflow-admin/{wf}/params/{name}/delete",
                        "POST /workflow-admin/{wf}/params/form",
                        "POST /workflow-admin/{wf}/params/{name}/form",
                        "GET /workflow-admin/{wf}/run",
                        "GET /workflow-admin/{wf}/browse/{param}",
                        "GET /workflow-admin/{wf}/browse/{param}/pick",
                        "POST /workflow-admin/{wf}/run",
                        "POST /workflow-admin/{wf}/run/start",
                        "GET /workflow-admin/{wf}/run/live/{runId}",
                        "GET /workflow-admin/{wf}/run/live/{runId}/stream",
                        "GET /workflow-admin/{wf}/run/{runId}/step/{index}/details",
                        "GET /workflow-admin/{wf}/run/{runId}/step/{index}/log",
                        "GET /workflow-admin/{wf}/run/{runId}/step/{index}/instance",
                        "GET /workflow-admin/{wf}/run/{runId}/scope",
                        "GET /workflow-admin/{wf}/run/{runId}/step/{index}/scope",
                        "GET /workflow-admin/{wf}/instance/{id}/view",
                        "POST /workflow-admin/{wf}/instance/{id}/delete",
                        "POST /workflow-admin/{wf}/instance/{instanceId}/continue",
                        "POST /workflow-admin/{wf}/instance/{instanceId}/resume/start",
                        "POST /workflow-admin/{wf}/instance/{instanceId}/resume");
    }

    @Test
    void an_unknown_workflow_step_or_parameter_is_not_found() throws Exception {
        assertThat(screens.get("/workflow-admin/nowhere")).isInstanceOf(UiResponse.NotFound.class);
        assertThat(screens.get("/workflow-admin/payroll/step/gone")).isInstanceOf(UiResponse.NotFound.class);
        assertThat(screens.post("/workflow-admin/payroll/step/gone/delete", null)).isInstanceOf(UiResponse.NotFound.class);
        assertThat(screens.get("/workflow-admin/payroll/params/gone/edit")).isInstanceOf(UiResponse.NotFound.class);
        assertThat(screens.get("/workflow-admin/payroll/instance/gone/view")).isInstanceOf(UiResponse.NotFound.class);
        assertThat(screens.get("/workflow-admin/payroll/run/live/gone/stream")).isInstanceOf(UiResponse.NotFound.class);
    }

    @Test
    void creating_answers_with_the_new_workflows_page_and_a_rejected_name_with_the_dialog_again() throws Exception {
        assertThat(screens.post("/workflow-admin/create", "{\"name\":\"invoices\"}")).isInstanceOf(UiResponse.Page.class);
        assertThat(screens.service.exists("invoices")).isTrue();

        UiResponse rejected = screens.post("/workflow-admin/create", "{\"name\":\"payroll\"}");
        assertThat(rejected).isInstanceOf(UiResponse.Patch.class);
        assertThat(screens.asJson(rejected)).contains("A workflow named 'payroll' already exists.", "wf-dialog");
    }

    @Test
    void a_step_is_added_found_by_its_name_edited_as_json_and_deleted() throws Exception {
        assertThat(screens.postAsJson("/workflow-admin/payroll/add/root", "{\"type\":\"assignvariables\",\"name\":\"set up\"}"))
                .contains("Step added.");
        assertThat(screens.service.require("payroll").getSteps()).hasSize(1);
        assertThat(screens.getAsJson("/workflow-admin/payroll")).contains("/workflow-admin/payroll/step/set%20up");
        assertThat(screens.getAsJson("/workflow-admin/payroll/step/set%20up")).contains("wf-dialog", "set up");
        assertThat(screens.getAsJson("/workflow-admin/payroll/step/set%20up/json")).contains("assignvariables");
        assertThat(screens.postAsJson("/workflow-admin/payroll/step/set%20up/json", "{\"json\":\"{ not json\"}"))
                .contains("Invalid step JSON");

        screens.post("/workflow-admin/payroll/step/set%20up/delete", null);
        assertThat(screens.service.require("payroll").getSteps()).isEmpty();
    }

    @Test
    void a_parameter_is_added_and_shows_on_the_run_form() throws Exception {
        assertThat(screens.postAsJson("/workflow-admin/payroll/params/create",
                "{\"name\":\"month\",\"type\":\"integer\",\"required\":true}")).contains("Parameter 'month' saved.", "Parameters (1)");
        assertThat(screens.getAsJson("/workflow-admin/payroll/run")).contains("\"month\"", "__persist");
    }

    @Test
    void the_dialog_closes_from_the_list_and_from_a_workflow() throws Exception {
        assertThat(screens.postAsJson("/workflow-admin/close-dialog", null)).contains("wf-dialog");
        assertThat(screens.postAsJson("/workflow-admin/payroll/close-dialog", null)).contains("wf-dialog");
    }

    @Test
    void the_file_chooser_lists_the_base_directory_and_picks_inside_it_only() throws Exception {
        Files.writeString(directory.resolve("ledger.csv"), "");
        screens.post("/workflow-admin/payroll/params/create", "{\"name\":\"file\",\"type\":\"path\"}");

        assertThat(screens.getAsJson("/workflow-admin/payroll/browse/file"))
                .contains("ledger.csv", "/workflow-admin/payroll/browse/file/pick?path=ledger.csv");
        assertThat(screens.asJson(screens.router.dispatch(screens.router.find("GET", "/workflow-admin/payroll/browse/file/pick")
                .orElseThrow().query("path", "../outside.txt").build()))).doesNotContain("outside");
    }

    @Test
    void a_streamed_run_starts_with_the_stream_of_its_page_and_ends_it_with_the_trace() throws Exception {
        String livePage = screens.postAsJson("/workflow-admin/payroll/run/start", "{\"__persist\":false}");
        Matcher stream = Pattern.compile("/workflow-admin/payroll/run/live/([0-9a-f]{12})/stream").matcher(livePage);
        assertThat(stream.find()).as("the live page names its stream: %s", livePage).isTrue();
        assertThat(livePage).contains("wf-run-live-" + stream.group(1));

        UiResponse answer = screens.get(stream.group());
        assertThat(answer).isInstanceOf(UiResponse.Stream.class);
        RecordingSink page = new RecordingSink();
        ((UiResponse.Stream) answer).open().accept(page);

        assertThat(page.closed.await(10, TimeUnit.SECONDS)).as("the stream ends with the run").isTrue();
        assertThat(page.events).isNotEmpty().allSatisfy(event -> assertThat(event).startsWith("patch "));
        assertThat(page.events.get(page.events.size() - 1)).contains("Success");
        assertThat(page.events.get(page.events.size() - 1))
                .as("the last event takes the stream's target off the page, so the page is not left listening")
                .startsWith("patch {\"patches\":[{\"op\":\"REPLACE\",\"targetId\":\"wf-run-live-" + stream.group(1) + "\"")
                .contains("\"node\":{\"type\":\"stack\",\"id\":\"run:payroll\"");
        assertThat(page.eventsAfterClose).as("nothing is sent once the stream has ended").isEmpty();
        assertThat(screens.getAsJson("/workflow-admin/payroll/run/live/" + stream.group(1))).contains("Success", "Run again");

        RecordingSink late = new RecordingSink();
        ((UiResponse.Stream) screens.get(stream.group())).open().accept(late);
        assertThat(late.closed.await(10, TimeUnit.SECONDS)).as("a late page gets the outcome and the end").isTrue();
        assertThat(late.events.get(late.events.size() - 1)).contains("Success");
    }

    @Test
    void a_streamed_run_that_is_refused_ends_its_stream_with_the_failure_in_place_of_the_streams_target() throws Exception {
        try (WorkflowAdminUiFixture refusing = new WorkflowAdminUiFixture(directory, null, workflowId -> {
            throw new IllegalStateException("payroll may not run here");
        })) {
            refusing.save("payroll");
            String livePage = refusing.postAsJson("/workflow-admin/payroll/run/start", "{\"__persist\":false}");
            Matcher stream = Pattern.compile("/workflow-admin/payroll/run/live/([0-9a-f]{12})/stream").matcher(livePage);
            assertThat(stream.find()).as("the live page names its stream: %s", livePage).isTrue();

            RecordingSink page = new RecordingSink();
            ((UiResponse.Stream) refusing.get(stream.group())).open().accept(page);

            assertThat(page.closed.await(10, TimeUnit.SECONDS)).as("the stream ends with the run").isTrue();
            String last = page.events.get(page.events.size() - 1);
            assertThat(last).contains("Workflow run failed", "payroll may not run here")
                    .as("the last event takes the stream's target off the page, as a run that ended does")
                    .startsWith("patch {\"patches\":[{\"op\":\"REPLACE\",\"targetId\":\"wf-run-live-" + stream.group(1) + "\"")
                    .contains("\"node\":{\"type\":\"stack\",\"id\":\"run:payroll\"")
                    .doesNotContain("\"id\":\"wf-run-live-" + stream.group(1) + "\"");
            assertThat(page.eventsAfterClose).as("nothing is sent once the stream has ended").isEmpty();

            RecordingSink late = new RecordingSink();
            ((UiResponse.Stream) refusing.get(stream.group())).open().accept(late);
            assertThat(late.closed.await(10, TimeUnit.SECONDS)).as("a late page gets the failure and the end").isTrue();
            assertThat(late.events.get(late.events.size() - 1)).contains("payroll may not run here", "\"id\":\"run:payroll\"");
        }
    }

    @Test
    void a_plain_run_answers_with_the_trace_whose_steps_open_from_the_run_store() throws Exception {
        String trace = screens.postAsJson("/workflow-admin/payroll/run", "{}");
        assertThat(trace).contains("Success");
        Matcher scope = Pattern.compile("/workflow-admin/payroll/run/[0-9a-f-]{36}/scope").matcher(trace);
        assertThat(scope.find()).isTrue();
        assertThat(screens.getAsJson(scope.group())).contains("Variable scope");
    }

    private static final class RecordingSink implements UiEventSink {

        final List<String> events = new CopyOnWriteArrayList<>();
        final CountDownLatch closed = new CountDownLatch(1);

        final List<String> eventsAfterClose = new CopyOnWriteArrayList<>();

        @Override
        public void send(String event, Object data) {
            (closed.getCount() == 0 ? eventsAfterClose : events).add(event + " " + UiEventSink.text(data));
        }

        @Override
        public void send(String event, long id, Object data) {
            send(event, data);
        }

        @Override
        public void heartbeat() {
        }

        @Override
        public void close() {
            closed.countDown();
        }

        @Override
        public void onClose(Runnable whenClosed) {
        }
    }
}
