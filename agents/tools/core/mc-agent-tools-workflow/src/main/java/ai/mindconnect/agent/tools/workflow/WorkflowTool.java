package ai.mindconnect.agent.tools.workflow;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.schema.SchemaValidator;
import ai.mindconnect.workflow.domain.HaltData;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.execution.WorkflowContext;
import ai.mindconnect.workflow.execution.WorkflowExecutorService;
import ai.mindconnect.workflow.execution.WorkflowResult;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshots;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.spi.SpiWorkflowContextFactory;
import ai.mindconnect.jackson.JsonMapperFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.Optional;

/**
 * One workflow as one agent tool. The parameter schema handed to the LLM is the workflow's
 * declared input schema ({@link WorkflowData#getParams()} via {@link Schema#toMap()});
 * arguments are validated against it before the run. Execution is synchronous on the
 * embedded engine — the definition is re-read from the repository per call, so admin-UI
 * edits apply to the very next invocation.
 *
 * <p>The run acts for the caller: the {@link ToolCallScope} this tool was created with goes
 * onto the run, so its tool-call steps resolve their tools for the same user, session and
 * agent a direct call would have; and with it the {@link ScopeHandOver}, so that a parallel
 * for-each works in the caller's scope on its threads too.
 *
 * <p>Outcomes map to LLM-readable text: the workflow result on success, a descriptive error
 * on failure, and for a halt (human-in-the-loop suspension) a message naming the inputs the
 * halt is waiting for — resuming from an agent is not supported.
 */
final class WorkflowTool implements Tool {

    private static final Logger log = LoggerFactory.getLogger(WorkflowTool.class);

    private final WorkflowDataRepository repository;
    private final String workflowId;
    private final Schema params;
    private final String description;
    private final Map<String, Object> attributes;
    private final Supplier<Map<String, String>> environment;
    private final JsonMapperFactory json;

    WorkflowTool(WorkflowDataRepository repository, String workflowId, WorkflowData snapshot,
                 Map<String, Object> attributes, Supplier<Map<String, String>> environment, JsonMapperFactory json) {
        this.environment = environment;
        this.json = json;
        this.repository = repository;
        this.workflowId = workflowId;
        this.params = snapshot.getParams() != null ? snapshot.getParams() : Schema.object();
        this.description = buildDescription(workflowId, snapshot);
        this.attributes = attributes;
    }

    /** A workflow's steps may do anything, so its run is treated as one that changes things. */
    @Override
    public boolean needsApproval() {
        return true;
    }

    @Override
    public ToolDefinition definition() {
        return new ToolDefinition(WorkflowToolProvider.TOOL_NAME_PREFIX + workflowId, description, params.toMap());
    }

    @Override
    public ToolOutput execute(ToolCall call) {
        return ToolOutput.ok(execute(call.arguments()));
    }

    /** The run's attributes, and the id its workflow is stored under, which its steps name things after. */
    private Map<String, Object> stored(Map<String, Object> given) {
        Map<String, Object> all = new LinkedHashMap<>(given == null ? Map.of() : given);
        all.put(WorkflowContext.STORED_WORKFLOW_ID, workflowId);
        return all;
    }

    public String execute(Map<String, Object> arguments) {
        WorkflowData wf = repository.findById(workflowId).orElse(null);
        if (wf == null) {
            return "Workflow '" + workflowId + "' no longer exists.";
        }
        Map<String, Object> args = arguments == null ? Map.of() : new LinkedHashMap<>(arguments);

        Schema declared = wf.getParams();
        if (declared != null && declared.getProperties() != null && !declared.getProperties().isEmpty()) {
            List<String> errors = SchemaValidator.validate(declared, args);
            if (!errors.isEmpty()) {
                return "Invalid arguments for workflow '" + workflowId + "': " + String.join("; ", errors);
            }
        }

        try {
            WorkflowResult result = new WorkflowExecutorService(SpiWorkflowContextFactory.create(json)).withEnvironment(environment)
                    .executeWorkflow(wf, args, stored(attributes));
            if (result.isError()) {
                Throwable error = result.getError();
                String message = error != null && error.getMessage() != null
                        ? error.getMessage() : String.valueOf(error);
                return "Workflow '" + workflowId + "' failed: " + message;
            }
            if (result.isHalted()) {
                return haltedMessage(wf, result);
            }
            Object value = result.getResult();
            String text = value == null ? "" : String.valueOf(value);
            return text.isBlank()
                    ? "The workflow '" + workflowId + "' completed successfully with no result."
                    : text;
        } catch (RuntimeException e) {
            log.warn("Workflow tool '{}' failed unexpectedly", workflowId, e);
            return "Workflow '" + workflowId + "' failed: " + e.getMessage();
        }
    }

    /** A halt is a human-in-the-loop suspension — tell the LLM what it is waiting for. */
    private String haltedMessage(WorkflowData wf, WorkflowResult result) {
        String waitingFor = Optional.ofNullable(result.getInstance())
                .flatMap(instance -> {
                    try {
                        return WorkflowInstanceSnapshots.pendingHalt(wf,
                                WorkflowInstanceSnapshots.capture(instance, System.currentTimeMillis()));
                    } catch (RuntimeException e) {
                        return Optional.<HaltData>empty();
                    }
                })
                .map(halt -> halt.getResumeParams() != null && halt.getResumeParams().getProperties() != null
                        ? String.join(", ", halt.getResumeParams().getProperties().keySet()) : "")
                .filter(s -> !s.isBlank())
                .map(s -> " It is waiting for input: " + s + ".")
                .orElse("");
        return "Workflow '" + workflowId + "' halted before completing." + waitingFor
                + " Resuming a halted workflow is not supported from agent tools yet — "
                + "a human can continue it in the workflow admin UI.";
    }

    private static String buildDescription(String workflowId, WorkflowData wf) {
        StringBuilder sb = new StringBuilder("Runs the workflow '").append(workflowId).append("'.");
        if (wf.getWorkflowType() != null && !wf.getWorkflowType().isBlank()) {
            sb.append(" Type: ").append(wf.getWorkflowType()).append(".");
        }
        Schema params = wf.getParams();
        if (params != null && params.getDescription() != null && !params.getDescription().isBlank()) {
            sb.append(" ").append(params.getDescription());
        }
        return sb.toString();
    }
}
