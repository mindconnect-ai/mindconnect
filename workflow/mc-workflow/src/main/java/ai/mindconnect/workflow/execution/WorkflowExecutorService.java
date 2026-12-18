package ai.mindconnect.workflow.execution;

import ai.mindconnect.workflow.domain.WorkflowData;
import lombok.Data;

import java.util.*;
import java.util.function.Supplier;

/** Primary entry point for executing and resuming workflows. */
@Data
public class WorkflowExecutorService {

    private final WorkflowContextFactory contextFactory;
    private List<WorkflowEventListener> eventListeners = new ArrayList<>();
    /** What the built-in {@code env} variable holds; the process environment unless the host says otherwise. */
    private Supplier<Map<String, String>> environment = WorkflowExecutorService::processEnvironment;

    public WorkflowExecutorService(WorkflowContextFactory contextFactory) {
        this.contextFactory = contextFactory;
    }

    /**
     * Where the built-in {@code env} variable comes from. By default it is the
     * process environment plus the system properties; a server that keeps
     * variables per user or per tenant hands in its own supplier, asked once per
     * run, so {@code ${env.OPENAI_API_KEY}} means the caller's key there.
     */
    public WorkflowExecutorService withEnvironment(Supplier<Map<String, String>> environment) {
        this.environment = Objects.requireNonNull(environment, "environment");
        return this;
    }

    /** The process environment with the system properties filled in where a name is not set. */
    public static Map<String, String> processEnvironment() {
        Map<String, String> env = new LinkedHashMap<>(System.getenv());
        System.getProperties().forEach((k, v) -> env.putIfAbsent(String.valueOf(k), String.valueOf(v)));
        return env;
    }

    public void addEventListener(WorkflowEventListener listener) {
        eventListeners.add(listener);
    }

    public boolean removeEventListener(WorkflowEventListener listener) {
        return eventListeners.remove(listener);
    }

    /**
     * Executes a workflow to completion (or until halted).
     *
     * @param params       initial input variables; may be null or empty
     */
    public WorkflowResult executeWorkflow(WorkflowData workflowData, Map<String, Object> params) {
        return executeWorkflow(workflowData, params, Map.of());
    }

    /**
     * Like {@link #executeWorkflow(WorkflowData, Map)}, with attributes every
     * step of the run can read (see {@link WorkflowContext#getAttributes()}) —
     * values the host hands the run, such as on whose behalf it happens.
     *
     * @param attributes attribute values by key; may be null or empty
     */
    public WorkflowResult executeWorkflow(WorkflowData workflowData, Map<String, Object> params,
                                          Map<String, Object> attributes) {
        WorkflowContext context = createContext(workflowData.getName());
        if (attributes != null) {
            attributes.forEach(context::setAttribute);
        }
        WorkflowInstance instance = new WorkflowInstance();
        instance.init(workflowData, null, context);
        Map<String, String> env = new LinkedHashMap<>(environment.get());
        instance.getVariableScope().assignValue("env", env, null);
        instance.assignParams(params);
        injectBuiltins(instance);
        return run(instance);
    }

    /**
     * Resumes a previously halted workflow.
     *
     * @param params   additional variables to inject before resuming
     */
    public WorkflowResult continueWorkflow(WorkflowInstance instance, Map<String, Object> params) {
        if (instance.getWorkflowContext() == null) {
            WorkflowContext context = createContext(instance.getConfig().getName());
            instance.setWorkflowContext(context);
        }
        instance.assignParams(params);
        injectBuiltins(instance);
        return run(instance);
    }

    /** Injects {@code env} only when missing, so an explicit param can override it. */
    private void injectBuiltins(WorkflowInstance instance) {
        if (instance.getVariableScope().getVariable("env") == null) {
            instance.assignParam("env", Collections.unmodifiableMap(environment.get()));
        }
    }

    private WorkflowContext createContext(String id) {
        WorkflowContext context = contextFactory.instantiate(id);
        context.setEventListeners(new ArrayList<>(this.eventListeners));
        return context;
    }

    private WorkflowResult run(WorkflowInstance instance) {
        try {
            instance.execute();
            return WorkflowResult.success(instance);
        } catch (HaltException halt) {
            return WorkflowResult.halted(instance, halt);
        } catch (StepExecutionException ex) {
            return WorkflowResult.error(instance, ex);
        } catch (Exception ex) {
            return WorkflowResult.error(instance, ex);
        }
    }
}
