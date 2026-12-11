package ai.mindconnect.agent.tools.workflow;

import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.workflow.execution.ThreadHandOver;
import ai.mindconnect.workflow.execution.WorkflowExecutorService;
import java.util.Map;
import java.util.function.Supplier;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.port.out.MultiToolProvider;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

/**
 * Exposes every workflow of the host's {@link WorkflowDataRepository} as an agent tool named
 * {@code workflow_<id>}. It never opens a store of its own: a host that offers no repository
 * offers no workflow tools. {@link #toolNames()} re-lists the store on every call, so a new
 * workflow is a tool on the very next lookup.
 */
public final class WorkflowToolProvider implements MultiToolProvider {

    /** Machine namespace: tool names compose as {@code group() + "_" + workflowId}. */
    public static final String GROUP = "workflow";
    public static final String TOOL_NAME_PREFIX = GROUP + "_";

    private static final Logger log = LoggerFactory.getLogger(WorkflowToolProvider.class);

    private WorkflowDataRepository repository;
    /** What a run's {@code env} variable holds; the process environment unless the host provides {@link EnvVarResolver}. */
    private Supplier<Map<String, String>> environment = WorkflowExecutorService::processEnvironment;
    /** The host's mapper factory, for a run's JSON support. */
    private JsonMapperFactory json;

    private ThreadHandOver handOver = ThreadHandOver.NONE;

    @Override
    public String group() {
        return GROUP;
    }

    /** @throws IllegalStateException when the environment carries no {@link WorkflowDataRepository} */
    @Override
    public void bind(ToolEnvironment env) {
        environment = env.get(EnvVarResolver.class)
                .<Supplier<Map<String, String>>>map(vars -> vars.shared()::asMap)
                .orElse(WorkflowExecutorService::processEnvironment);
        json = env.require(JsonMapperFactory.class);
        handOver = ScopeHandOver.of(env.get(ScopeSupplier.class));
        repository = env.get(WorkflowDataRepository.class).orElseThrow(() -> new IllegalStateException(
                "WorkflowToolProvider: the tool environment carries no WorkflowDataRepository"
                        + " — no workflow tools available"));
        log.info("WorkflowToolProvider: offering the host's workflows as tools (currently {})",
                toolNames().size());
    }

    @Override
    public Set<String> toolNames() {
        if (repository == null) {
            return Set.of();
        }
        try {
            Set<String> names = new LinkedHashSet<>();
            for (String id : repository.listIds()) {
                names.add(TOOL_NAME_PREFIX + id);
            }
            return Set.copyOf(names);
        } catch (RuntimeException e) {
            log.warn("WorkflowToolProvider: cannot list workflow store ({})", e.getMessage());
            return Set.of();
        }
    }

    @Override
    public boolean isAvailable() {
        return repository != null;
    }

    @Override
    public Optional<Tool> create(String toolName, ToolBinding binding, Optional<ToolCallScope> caller) {
        if (repository == null || !toolName.startsWith(TOOL_NAME_PREFIX)) {
            return Optional.empty();
        }
        String workflowId = toolName.substring(TOOL_NAME_PREFIX.length());
        // The run acts for this scope: its tool steps resolve their tools with it.
        // The tool catalog probes with no caller, which a run tolerates.
        return repository.findById(workflowId)
                .map(wf -> new WorkflowTool(repository, workflowId, wf, attributes(caller), environment, json));
    }

    /** What a run carries: on whose behalf, where there is a caller, and the scope to its threads. */
    private Map<String, Object> attributes(Optional<ToolCallScope> caller) {
        Map<String, Object> attributes = new java.util.HashMap<>();
        attributes.put(ThreadHandOver.class.getName(), handOver);
        caller.ifPresent(scope -> attributes.put(ToolCallScope.class.getName(), scope));
        return Map.copyOf(attributes);
    }
}
