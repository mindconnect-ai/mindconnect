package ai.mindconnect.workflow.admin.api;

import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.jackson.WorkflowObjectMapperFactory;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import ai.mindconnect.workflow.admin.run.RunThreadContext;
import ai.mindconnect.workflow.execution.StepInstance;
import ai.mindconnect.workflow.execution.WorkflowEventListener;
import ai.mindconnect.workflow.run.WorkflowRunner;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * External REST API for workflows, a thin shell over {@link WorkflowAdminService}.
 * Definitions travel as opaque JSON ({@link JsonNode}), which keeps the API stable
 * against step-type evolution and the OpenAPI schema a plain object.
 *
 * <p>Spelled as the rest of {@code /api}: a list comes as {@code {data, hasMore}}, an outcome, a status
 * and a step's state in lower case, and a refusal as {@code {error, code}}: {@code not_found} (404) and
 * {@code invalid} (400) here, {@code forbidden} (403) by the host's error advice where it has one.
 */
@Tag(name = "Workflows", description = "Workflow definitions (opaque JSON documents), "
        + "synchronous and streaming runs, and halted instances that can be resumed.")
@RestController
public class WorkflowApiController {

    /** The outcome of a run or resume call; {@code outcome} is {@code success}, {@code halted} or {@code error}. */
    public record RunResult(String outcome, String instanceId, String result, String error) {}

    /** A list as {@code /api} gives one: all there is, so {@code hasMore} is false. */
    public record ListResult<T>(List<T> data, boolean hasMore) {

        static <T> ListResult<T> of(List<T> data) {
            return new ListResult<>(data, false);
        }
    }

    /** One stored run (the instance IS the run record). */
    public record InstanceInfo(String instanceId, String workflowName, String workflowId, String startedBy,
                               String status, long startedAt, long suspendedAt) {}

    private final ObjectMapper workflowMapper;

    private final WorkflowAdminService service;

    /** What a run carries onto its worker thread: the host's, or nothing. */
    private final RunThreadContext runContext;

    public WorkflowApiController(WorkflowAdminService service, JsonMapperFactory json) {
        this(service, RunThreadContext.NONE, json);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public WorkflowApiController(WorkflowAdminService service,
                                 ObjectProvider<RunThreadContext> runContext,
                                 JsonMapperFactory json) {
        this(service, runContext.getIfAvailable(() -> RunThreadContext.NONE), json);
    }

    WorkflowApiController(WorkflowAdminService service, RunThreadContext runContext,
                          JsonMapperFactory json) {
        this.service = service;
        this.runContext = runContext;
        this.workflowMapper = WorkflowObjectMapperFactory.create(json);
    }

    @Operation(summary = "List workflows")
    @GetMapping("/api/workflows")
    public ListResult<WorkflowAdminService.WorkflowInfo> list() {
        return ListResult.of(service.list(null));
    }

    @Operation(summary = "Get a workflow definition",
            description = "Returns the persisted workflow document verbatim (each step "
                    + "names its type in \"type\") — the same JSON a PUT accepts.")
    @GetMapping("/api/workflows/{id}")
    public JsonNode get(@PathVariable String id) {
        return workflowMapper.valueToTree(workflow(id));
    }

    @Operation(summary = "Create or replace a workflow definition",
            description = "The body is the full workflow document as returned by GET; "
                    + "400 when it does not parse as a workflow.")
    @PutMapping("/api/workflows/{id}")
    public WorkflowAdminService.WorkflowInfo save(@PathVariable String id, @RequestBody JsonNode definition) {
        WorkflowData wf;
        try {
            wf = workflowMapper.treeToValue(definition, WorkflowData.class);
        } catch (Exception e) {
            throw DomainException.invalid("The body is no workflow: " + e.getMessage());
        }
        service.save(id, wf);
        return new WorkflowAdminService.WorkflowInfo(id,
                wf.getName() != null && !wf.getName().isBlank() ? wf.getName() : id,
                wf.getSteps() != null ? wf.getSteps().size() : 0);
    }

    @Operation(summary = "Delete a workflow definition")
    @DeleteMapping("/api/workflows/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        if (!service.delete(id)) {
            throw NotFoundException.of("Workflow", id);
        }
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Run a workflow",
            description = "Synchronous run with the given parameters. A halted run (form/"
                    + "halt step) persists its instance and reports halted with the "
                    + "instanceId to resume; persist=true also keeps finished runs as "
                    + "inspectable history.")
    @PostMapping("/api/workflows/{id}/run")
    public RunResult run(@PathVariable String id,
                         @RequestBody(required = false) Map<String, Object> params,
                         @RequestParam(defaultValue = "false") boolean persist) {
        WorkflowData wf = workflow(id);
        return toResult(runContext.call(() -> service.run(id, wf, params, null, persist)));
    }

    /** Errors surface both as a step event with state {@code error} and in the result. */
    @Operation(summary = "Run a workflow (SSE progress stream)",
            description = "Like run, but streams progress as Server-Sent Events, each frame "
                    + "{event: {type, …}} as every stream of /api sends it: one {type: 'step', step, "
                    + "stepType, state, error?} per executed step, then {type: 'result', outcome, "
                    + "instanceId, result, error} with the RunResult.")
    @PostMapping(value = "/api/workflows/{id}/run/stream",
            produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streaming(
            @PathVariable String id,
            @RequestBody(required = false) Map<String, Object> params,
            @RequestParam(defaultValue = "false") boolean persist) {
        WorkflowData wf = workflow(id);
        // No time limit: the stream ends with the run, and a run's result has no other way to the caller.
        var emitter = new SseEmitter(0L);

        var progress = new WorkflowEventListener() {
            private void send(String state, StepInstance<?> step, String error) {
                try {
                    var payload = workflowMapper.createObjectNode()
                            .put("type", "step")
                            .put("step", step.getConfig().getName())
                            .put("stepType", step.getConfig().getType())
                            .put("state", state);
                    if (error != null) payload.put("error", error);
                    emitter.send(frame(payload));
                } catch (Exception ignored) {
                    // Client gone; the run itself continues.
                }
            }
            @Override public void onStepStarting(StepInstance<?> s) { send("running", s, null); }
            @Override public void onStepFinished(StepInstance<?> s)  { send("finished", s, null); }
            @Override public void onStepFailed(StepInstance<?> s, Exception e) { send("error", s, e.getMessage()); }
        };

        // The run is synchronous, so a worker runs it while the emitter streams.
        Thread.ofVirtual().name("wf-run-stream-" + id).start(runContext.carry(() -> {
            try {
                WorkflowRunner.RunReport report = service.run(id, wf, params, progress, persist);
                var result = workflowMapper.createObjectNode().put("type", "result");
                result.setAll((ObjectNode) workflowMapper.valueToTree(toResult(report)));
                emitter.send(frame(result));
                emitter.complete();
            } catch (Exception e) {
                emitter.completeWithError(e);
            }
        }));
        return emitter;
    }

    @Operation(summary = "List a workflow's stored runs",
            description = "The instance IS the run record: halted runs waiting to be "
                    + "resumed, plus finished runs kept with persist=true.")
    @GetMapping("/api/workflows/{id}/instances")
    public ListResult<InstanceInfo> instancesOf(@PathVariable String id) {
        return ListResult.of(service.instancesOf(id).stream().map(WorkflowApiController::toInfo).toList());
    }

    @Operation(summary = "Get a run instance")
    @GetMapping("/api/workflow-instances/{instanceId}")
    public InstanceInfo instance(@PathVariable String instanceId) {
        return toInfo(run(instanceId));
    }

    @Operation(summary = "Resume a halted instance",
            description = "Continues a halted run with the given parameters (form values "
                    + "etc.); the instance is overwritten in place. 400 when the instance "
                    + "is finished history, 404 when its workflow definition is gone.")
    @PostMapping("/api/workflow-instances/{instanceId}/resume")
    public RunResult resume(@PathVariable String instanceId,
                            @RequestBody(required = false) Map<String, Object> params) {
        WorkflowInstanceSnapshot snapshot = run(instanceId);
        if (WorkflowAdminService.statusOf(snapshot) != WorkflowInstanceSnapshot.Status.HALTED) {
            throw DomainException.invalid("The run " + instanceId + " is not halted: there is nothing to resume");
        }
        // By the id the run names, or for an older run by its name, as before.
        String workflowId = snapshot.storedWorkflowId();
        WorkflowData wf = workflow(workflowId);
        return toResult(runContext.call(() -> service.resume(workflowId, wf, snapshot, params)));
    }

    @Operation(summary = "Delete a run instance")
    @DeleteMapping("/api/workflow-instances/{instanceId}")
    public ResponseEntity<Void> deleteInstance(@PathVariable String instanceId) {
        if (!service.deleteInstance(instanceId)) {
            throw NotFoundException.of("Workflow run", instanceId);
        }
        return ResponseEntity.noContent().build();
    }

    /** What is not there, or not there for the caller: {@code 404}. */
    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<Map<String, String>> notFound(NotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage(), "code", "not_found"));
    }

    /** A request that cannot be used as it is: {@code 400}, with the refusal's code. */
    @ExceptionHandler(DomainException.class)
    public ResponseEntity<Map<String, String>> invalid(DomainException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage(), "code", e.code().toLowerCase(Locale.ROOT)));
    }

    /** A frame as every stream of {@code /api} sends one: {@code {event: {type, …}}}, without an SSE event name. */
    private SseEmitter.SseEventBuilder frame(JsonNode event) {
        return SseEmitter.event().data(workflowMapper.createObjectNode().set("event", event).toString(),
                MediaType.APPLICATION_JSON);
    }

    private WorkflowData workflow(String id) {
        return service.find(id).orElseThrow(() -> NotFoundException.of("Workflow", id));
    }

    private WorkflowInstanceSnapshot run(String instanceId) {
        return service.instance(instanceId).orElseThrow(() -> NotFoundException.of("Workflow run", instanceId));
    }

    private static String lower(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    private static RunResult toResult(WorkflowRunner.RunReport report) {
        return new RunResult(lower(report.outcome()), report.instanceId(),
                report.result(), report.error());
    }

    private static InstanceInfo toInfo(WorkflowInstanceSnapshot s) {
        return new InstanceInfo(s.getInstanceId(), s.getWorkflowName(), s.storedWorkflowId(), s.getStartedBy(),
                lower(WorkflowAdminService.statusOf(s)), s.getStartedAt(), s.getSuspendedAt());
    }
}
