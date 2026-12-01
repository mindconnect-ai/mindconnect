package ai.mindconnect.workflow.admin.run;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.jackson.WorkflowObjectMapperFactory;
import ai.mindconnect.workflow.domain.StepData;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.edit.WorkflowMutator;
import ai.mindconnect.workflow.execution.LogEntry;
import ai.mindconnect.workflow.execution.StepExecutionInfo;
import ai.mindconnect.workflow.execution.StepInstance;
import ai.mindconnect.workflow.execution.VariableScope;
import ai.mindconnect.workflow.execution.WorkflowContext;
import ai.mindconnect.workflow.execution.WorkflowContextFactory;
import ai.mindconnect.workflow.execution.WorkflowInstance;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshots;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;
import ai.mindconnect.workflow.spi.SpiWorkflowContextFactory;
import ai.mindconnect.workflow.execution.WorkflowEventListener;
import ai.mindconnect.workflow.execution.WorkflowExecutorService;
import ai.mindconnect.workflow.execution.WorkflowResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.Set;

/**
 * Executes a workflow while recording each executed step, so the admin can
 * render the run; entries keep the step's name, the editor's address.
 *
 * <p>Everything is captured as plain data at event time: a {@link VariableScope}
 * keeps mutating as later steps run, and a {@link StepInstance} would keep its
 * context's script engines alive for as long as the run is retained.
 */
public class WorkflowRunService {

    /** Read-only here: used to check whether a step name exists in the definition. */
    private static final WorkflowMutator MUTATOR = new WorkflowMutator();

    /**
     * One variable as the scope tree shows it.
     *
     * @param entries for a map or a collection, its members as their own
     *                snapshots, so the tree can nest them instead of printing
     *                one enormous line. Empty for scalars.
     */
    public record VarSnapshot(String name, String type, String value, List<VarSnapshot> entries) {

        static VarSnapshot scalar(String name, String type, String value) {
            return new VarSnapshot(name, type, value, List.of());
        }

        public boolean hasEntries() {
            return entries != null && !entries.isEmpty();
        }
    }

    /**
     * A {@link VariableScope}, shaped like the runtime type: a flattened map would
     * hide the level a variable lives on and any shadowing.
     *
     * @param parentScope {@code null} at the root (the workflow's own scope)
     */
    public record ScopeSnapshot(String name, List<VarSnapshot> variables, ScopeSnapshot parentScope) {}

    /** One log line emitted by a step. */
    public record LogLine(String level, String message) {}

    /**
     * One executed step, linked back to the source step by name.
     *
     * @param index        position in the run's flat list — how the UI addresses
     *                     this entry, since the same step can run many times
     *                     (once per for-each iteration)
     * @param ref          the step's name, when it is a step the editor can open;
     *                     null for the workflow itself and for blocks the engine
     *                     mints at runtime, which exist only in the run
     * @param children     what this step ran inside itself, in execution order
     * @param scope        the step's scope as it stood when the step finished
     * @param instanceJson the step instance's own state, without the runtime collaborators
     */
    public record RunEntry(int index, String ref, String type, String name, String state,
                           String result, String error, String assignedVar,
                           long startTime, long endTime, long durationInMs,
                           List<LogLine> logs, ScopeSnapshot scope, String instanceJson,
                           List<RunEntry> children) {}

    /** What a step's event callback captured, before the tree is assembled. */
    private record Captured(String ref, String type, String name, String state,
                            String result, String error, String assignedVar,
                            long startTime, long endTime, long durationInMs,
                            List<LogLine> logs, ScopeSnapshot scope, String instanceJson) {}

    /** How a run ended; {@code HALTED} is a deliberate suspension, not a failure. */
    public enum Outcome { SUCCESS, HALTED, ERROR }

    /**
     * The outcome of a run plus the per-step trace.
     *
     * @param roots      the trace as a tree, nested as the steps ran
     * @param steps      the same entries, flattened in execution order; the UI
     *                   addresses an entry by its index in <em>this</em> list
     * @param scope      the workflow-level variables as the run left them
     * @param instanceId set only when the instance was written out
     */
    public record RunReport(Outcome outcome, String result, String error,
                            List<RunEntry> roots, List<RunEntry> steps, ScopeSnapshot scope,
                            String instanceId) {
        public boolean success() { return outcome == Outcome.SUCCESS; }
    }

    /** Where a suspended run is written so it can be picked up later. May be null. */
    private final WorkflowInstanceRepository workflowInstanceRepository;
    /** What a run's {@code env} variable holds — see {@link WorkflowExecutorService#withEnvironment}. */
    private final Supplier<Map<String, String>> environment;

    /** A mapper of its own, so the trace format does not drift with the shared mapper's settings. */
    private final com.fasterxml.jackson.databind.ObjectMapper traceJson;
    /** The workflow store's mapper: a step's definition shows as it sits on disk. */
    private final com.fasterxml.jackson.databind.ObjectMapper stepJson;
    /** Hands the runs' contexts the host's modules for their JSON support. */
    private final JsonMapperFactory json;

    public WorkflowRunService(JsonMapperFactory json) {
        this(null, json);
    }

    public WorkflowRunService(WorkflowInstanceRepository workflowInstanceRepository, JsonMapperFactory json) {
        this(workflowInstanceRepository, WorkflowExecutorService::processEnvironment, json);
    }

    /**
     * @param environment what a run's {@code env} variable holds; the process environment when null
     * @param json        the host's mapper factory, which the trace and the step views are written with
     */
    public WorkflowRunService(WorkflowInstanceRepository workflowInstanceRepository, Supplier<Map<String, String>> environment,
                              JsonMapperFactory json) {
        this.workflowInstanceRepository = workflowInstanceRepository;
        this.environment = environment != null ? environment : WorkflowExecutorService::processEnvironment;
        this.traceJson = json.create();
        this.stepJson = WorkflowObjectMapperFactory.create(json);
        this.json = json;
    }

    public RunReport run(WorkflowData wf, Map<String, Object> params) {
        return run(wf, params, null);
    }

    /** With a listener that observes the execution live, for streaming progress to a UI. */
    public RunReport run(WorkflowData wf, Map<String, Object> params,
                         ai.mindconnect.workflow.execution.WorkflowEventListener extraListener) {
        return run(wf, params, extraListener, false);
    }

    /**
     * @param persist keep the instance as history even when the run finishes.
     *                A halted run is always written — the suspension would be
     *                unreachable otherwise.
     */
    public RunReport run(WorkflowData wf, Map<String, Object> params,
                         ai.mindconnect.workflow.execution.WorkflowEventListener extraListener,
                         boolean persist) {
        return run(wf, params, extraListener, persist, Map.of());
    }

    /**
     * With attributes for its steps (see {@link WorkflowContext#getAttributes()});
     * they are not part of a suspension, so a resumed run starts without them.
     */
    public RunReport runWithAttributes(WorkflowData wf, Map<String, Object> params,
                                       Map<String, Object> attributes) {
        return run(wf, params, null, false, attributes);
    }

    private RunReport run(WorkflowData wf, Map<String, Object> params,
                          ai.mindconnect.workflow.execution.WorkflowEventListener extraListener,
                          boolean persist, Map<String, Object> attributes) {
        Recorder recorder = new Recorder(wf);
        // SPI factory wires every WorkflowConfigurer on the classpath — so the
        // json:, javascript:, … resolvers are all active during the run.
        WorkflowContextFactory factory = SpiWorkflowContextFactory.create(json);
        WorkflowExecutorService service = new WorkflowExecutorService(factory).withEnvironment(environment);
        service.addEventListener(recorder);
        if (extraListener != null) {
            service.addEventListener(extraListener);
        }

        long startedAt = System.currentTimeMillis();
        try {
            return report(wf, service.executeWorkflow(wf, params == null ? Map.of() : params, attributes),
                    recorder, null, startedAt, persist);
        } catch (Exception e) {
            return failed(e);
        }
    }

    /** The instance is rebuilt around a new context; the snapshot never held the old one. */
    public RunReport resume(WorkflowData wf, WorkflowInstanceSnapshot snapshot,
                            Map<String, Object> params) {
        return resume(wf, snapshot, params, null);
    }

    /** Like {@link #resume(WorkflowData, WorkflowInstanceSnapshot, Map)}, with an extra listener (live views). */
    public RunReport resume(WorkflowData wf, WorkflowInstanceSnapshot snapshot,
                            Map<String, Object> params,
                            ai.mindconnect.workflow.execution.WorkflowEventListener extraListener) {
        Recorder recorder = new Recorder(wf);
        WorkflowContextFactory factory = SpiWorkflowContextFactory.create(json);
        WorkflowContext context = factory.instantiate(wf.getName());
        // On the instance's own context: continueWorkflow builds a context only
        // for an instance that has none.
        context.addEventListener(recorder);
        if (extraListener != null) {
            context.addEventListener(extraListener);
        }

        try {
            WorkflowInstance restored = WorkflowInstanceSnapshots.restore(wf, snapshot, context);
            WorkflowResult result = new WorkflowExecutorService(factory).withEnvironment(environment)
                    .continueWorkflow(restored, params == null ? Map.of() : params);

            // Saved again under the same id, so the id and the history stay stable
            // across halts; a resumed run was kept when it halted, so it stays kept.
            return report(wf, result, recorder, snapshot,
                    snapshot.getStartedAt() > 0 ? snapshot.getStartedAt() : snapshot.getSuspendedAt(),
                    true);
        } catch (Exception e) {
            // Nothing got persisted: the suspension is untouched and can be retried.
            return failed(e);
        }
    }

    private RunReport report(WorkflowData wf, WorkflowResult result, Recorder recorder,
                             WorkflowInstanceSnapshot prior, long startedAt, boolean persist) {
        Outcome outcome = result.isSuccess() ? Outcome.SUCCESS
                : result.isHalted() ? Outcome.HALTED
                : Outcome.ERROR;
        Object value = result.getResult();
        Trace trace = assemble(result.getInstance(), recorder.captured);

        // A resume records only its own segment; prepending the earlier ones
        // makes every report the full run.
        if (prior != null && prior.getRunTraceJson() != null && !prior.getRunTraceJson().isBlank()) {
            trace = prepend(readTrace(prior.getRunTraceJson()), trace);
        }

        RunReport report = new RunReport(outcome,
                value == null ? null : String.valueOf(value),
                outcome == Outcome.ERROR ? message(result.getError()) : null,
                trace.roots(),
                trace.flat(),
                result.getInstance() == null ? null : scopeOf(result.getInstance()),
                prior == null ? null : prior.getInstanceId());

        // The instance is the run record: always written on a halt, else only when history is wanted.
        boolean keep = outcome == Outcome.HALTED || persist || prior != null;
        if (workflowInstanceRepository != null && result.getInstance() != null && keep) {
            String instanceId = workflowInstanceRepository.save(
                    snapshotFor(wf, outcome, result, report, prior, startedAt));
            return new RunReport(report.outcome(), report.result(), report.error(),
                    report.roots(), report.steps(), report.scope(), instanceId);
        }
        return report;
    }

    /**
     * The instance as it goes to the store: for a halt the captured resume chain,
     * for a finished run a frame-less record — same id as before when resuming,
     * status and full trace always.
     */
    private WorkflowInstanceSnapshot snapshotFor(WorkflowData wf, Outcome outcome,
                                                        WorkflowResult result, RunReport report,
                                                        WorkflowInstanceSnapshot prior,
                                                        long startedAt) {
        long now = System.currentTimeMillis();
        WorkflowInstanceSnapshot snap = outcome == Outcome.HALTED
                ? WorkflowInstanceSnapshots.capture(result.getInstance(), now)
                : new WorkflowInstanceSnapshot();
        if (outcome != Outcome.HALTED) {
            snap.setWorkflowName(wf.getName());
            snap.setSuspendedAt(now);
        }
        snap.setInstanceId(prior == null ? null : prior.getInstanceId());
        snap.setStartedAt(startedAt > 0 ? startedAt : now);
        snap.setStatus(switch (outcome) {
            case SUCCESS -> WorkflowInstanceSnapshot.Status.FINISHED;
            case HALTED -> WorkflowInstanceSnapshot.Status.HALTED;
            case ERROR -> WorkflowInstanceSnapshot.Status.ERROR;
        });
        snap.setRunTraceJson(writeTrace(report));
        return snap;
    }

    private RunReport failed(Exception e) {
        return new RunReport(Outcome.ERROR, null, message(e), List.of(), List.of(), null, null);
    }

    /**
     * The run a stored instance describes, rendered like the run that produced it.
     * Without a stored trace the report is empty but keeps the outcome; a null
     * status reads as HALTED.
     */
    public RunReport traceReport(WorkflowInstanceSnapshot snap) {
        WorkflowInstanceSnapshot.Status status =
                snap.getStatus() == null ? WorkflowInstanceSnapshot.Status.HALTED : snap.getStatus();
        Outcome outcome = switch (status) {
            case FINISHED -> Outcome.SUCCESS;
            case HALTED -> Outcome.HALTED;
            case ERROR -> Outcome.ERROR;
        };
        RunReport stored = snap.getRunTraceJson() == null || snap.getRunTraceJson().isBlank()
                ? new RunReport(outcome, null, null, List.of(), List.of(), null, null)
                : readReport(snap.getRunTraceJson());
        return new RunReport(stored.outcome(), stored.result(), stored.error(),
                stored.roots(), stored.steps(), stored.scope(), snap.getInstanceId());
    }

    private String writeTrace(RunReport report) {
        try {
            // Without the id: the store may not have assigned one yet, and the
            // reader takes it from the snapshot it came out of anyway.
            return traceJson.writeValueAsString(new RunReport(report.outcome(),
                    report.result(), report.error(), report.roots(), report.steps(),
                    report.scope(), null));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialise the run trace", e);
        }
    }

    private RunReport readReport(String json) {
        try {
            return traceJson.readValue(json, RunReport.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Cannot read a stored run trace", e);
        }
    }

    private Trace readTrace(String json) {
        RunReport stored = readReport(json);
        return new Trace(stored.roots(), stored.steps());
    }

    /** Renumbers the flat indexes over all segments, since the UI addresses an entry by them. */
    private static Trace prepend(Trace earlier, Trace current) {
        List<RunEntry> flat = new ArrayList<>();
        List<RunEntry> roots = new ArrayList<>();
        for (RunEntry root : earlier.roots()) {
            roots.add(renumber(root, flat));
        }
        for (RunEntry root : current.roots()) {
            roots.add(renumber(root, flat));
        }
        return new Trace(List.copyOf(roots), List.copyOf(flat));
    }

    /** Rebuilds an entry tree with fresh flat indexes, parent before children — same order {@code build} uses. */
    private static RunEntry renumber(RunEntry e, List<RunEntry> flat) {
        int index = flat.size();
        flat.add(null);
        List<RunEntry> children = new ArrayList<>();
        for (RunEntry child : e.children()) {
            children.add(renumber(child, flat));
        }
        RunEntry self = new RunEntry(index, e.ref(), e.type(), e.name(), e.state(),
                e.result(), e.error(), e.assignedVar(), e.startTime(), e.endTime(),
                e.durationInMs(), e.logs(), e.scope(), e.instanceJson(), List.copyOf(children));
        flat.set(index, self);
        return self;
    }

    /**
     * Snapshots each step inside its own event callback, keyed by instance identity.
     * Synchronized because a parallel for-each fires its listeners from worker threads.
     */
    private class Recorder implements WorkflowEventListener {
        private final WorkflowData wf;
        private final Map<StepInstance<?>, Captured> captured =
                Collections.synchronizedMap(new IdentityHashMap<>());

        Recorder(WorkflowData wf) {
            this.wf = wf;
        }

        @Override
        public void afterStepExecute(StepInstance<?> instance) {
            captured.put(instance, capture(wf, instance, null));
        }

        @Override
        public void onStepExecuteError(StepInstance<?> instance, Exception e) {
            captured.put(instance, capture(wf, instance, e));
        }
    }

    private record Trace(List<RunEntry> roots, List<RunEntry> flat) {}

    /**
     * Anything captured but not reachable from the instance graph is appended
     * rather than dropped: a trace that quietly loses steps would hide an engine gap.
     */
    private static Trace assemble(WorkflowInstance root, Map<StepInstance<?>, Captured> captured) {
        List<RunEntry> flat = new ArrayList<>();
        List<RunEntry> roots = new ArrayList<>();
        Set<StepInstance<?>> placed = Collections.newSetFromMap(new IdentityHashMap<>());

        if (root != null) {
            RunEntry rootEntry = build(root, captured, flat, placed);
            if (rootEntry != null) {
                roots.add(rootEntry);
            }
        }
        synchronized (captured) {
            for (Map.Entry<StepInstance<?>, Captured> e : captured.entrySet()) {
                if (!placed.contains(e.getKey())) {
                    roots.add(entry(flat.size(), e.getValue(), List.of(), flat));
                }
            }
        }
        return new Trace(List.copyOf(roots), List.copyOf(flat));
    }

    private static RunEntry build(StepInstance<?> instance, Map<StepInstance<?>, Captured> captured,
                                  List<RunEntry> flat, Set<StepInstance<?>> placed) {
        Captured data = captured.get(instance);
        if (data == null) {
            return null; // never finished (a halt below it, say) — nothing to show
        }
        placed.add(instance);

        // Reserve this entry's index before descending, so a parent always
        // precedes its children in the flat list and the numbering reads in
        // execution order.
        int index = flat.size();
        flat.add(null);

        List<RunEntry> children = new ArrayList<>();
        for (StepInstance<?> child : instance.getChildInstances()) {
            RunEntry built = build(child, captured, flat, placed);
            if (built != null) {
                children.add(built);
            }
        }

        RunEntry self = new RunEntry(index, data.ref(), data.type(), data.name(), data.state(),
                data.result(), data.error(), data.assignedVar(), data.startTime(), data.endTime(), data.durationInMs(),
                data.logs(), data.scope(), data.instanceJson(), List.copyOf(children));
        flat.set(index, self);
        return self;
    }

    private static RunEntry entry(int index, Captured data, List<RunEntry> children,
                                  List<RunEntry> flat) {
        RunEntry self = new RunEntry(index, data.ref(), data.type(), data.name(), data.state(),
                data.result(), data.error(), data.assignedVar(), data.startTime(), data.endTime(), data.durationInMs(),
                data.logs(), data.scope(), data.instanceJson(), children);
        flat.add(self);
        return self;
    }

    /** The most useful line we can show the user for a failed run. */
    private static String message(Throwable error) {
        if (error == null) return "Execution failed.";
        // Step failures wrap the real cause; the cause is what the user needs.
        Throwable root = error.getCause() != null ? error.getCause() : error;
        String msg = root.getMessage();
        return msg == null || msg.isBlank() ? root.getClass().getSimpleName() : msg;
    }

    /** Runs inside the step's own event callback. */
    private Captured capture(WorkflowData wf, StepInstance<?> instance, Exception error) {
        StepData cfg = instance.getConfig();
        String name = cfg.getName() == null ? "(unnamed)" : cfg.getName();
        String state = instance.getState() == null ? "?" : instance.getState().name();
        Object res = instance.getResult();
        StepExecutionInfo info = instance.getStepExecutionInfo();
        return new Captured(
                refOf(wf, cfg),
                cfg.getType(),
                name,
                state,
                res == null ? null : String.valueOf(res),
                error == null ? null : error.getMessage(),
                assignedVarsOf(cfg),
                info == null ? 0L : info.getStartTime(),
                info == null ? 0L : info.getEndTime(),
                info == null ? 0L : info.getDurationInMs(),
                logsOf(instance),
                scopeOf(instance),
                RunInstanceJson.of(instance, error, stepJson));
    }

    /**
     * The variables this step wrote its result into, or null when it wrote none;
     * an assign-variables step names its targets in its assignments, not in
     * {@code assignResultToVar}.
     */
    private static String assignedVarsOf(StepData cfg) {
        List<String> vars = new ArrayList<>();
        if (cfg.getAssignResultToVar() != null && !cfg.getAssignResultToVar().isBlank()) {
            vars.add(cfg.getAssignResultToVar());
        }
        if (cfg instanceof ai.mindconnect.workflow.domain.AssignVariablesData a
                && a.getVariableAssignments() != null) {
            a.getVariableAssignments().forEach(va -> {
                if (va.getVarName() != null && !va.getVarName().isBlank()) {
                    vars.add(va.getVarName());
                }
            });
        }
        return vars.isEmpty() ? null : String.join(", ", vars);
    }

    /**
     * The editor address of the step, or null when its name does not resolve in
     * the workflow: runtime-minted blocks are not in the definition, and "open
     * step" on them would be a 404.
     */
    private static String refOf(WorkflowData wf, StepData cfg) {
        if (cfg instanceof WorkflowData || cfg.getName() == null) {
            return null;
        }
        return MUTATOR.find(wf, cfg.getName()) == null ? null : cfg.getName();
    }

    private static List<LogLine> logsOf(StepInstance<?> instance) {
        StepExecutionInfo info = instance.getStepExecutionInfo();
        if (info == null || info.getLogs() == null) return List.of();
        List<LogLine> lines = new ArrayList<>();
        for (LogEntry e : info.getLogs()) {
            lines.add(new LogLine(e.getLevel(), e.getMessage()));
        }
        return List.copyOf(lines);
    }

    /** This step's own scope, with its {@code parentScope} chain hanging off it. */
    private static ScopeSnapshot scopeOf(StepInstance<?> instance) {
        return snapshot(instance.getVariableScope());
    }

    private static ScopeSnapshot snapshot(VariableScope scope) {
        if (scope == null) return null;
        return new ScopeSnapshot(
                scope.getScopeName() == null ? "(root)" : scope.getScopeName(),
                variablesOf(scope),
                snapshot(scope.getParentScope()));
    }

    private static List<VarSnapshot> variablesOf(VariableScope scope) {
        Map<String, VariableScope.Variable> own = scope.getVariablesMap();
        if (own == null || own.isEmpty()) return List.of();
        List<VarSnapshot> out = new ArrayList<>();
        own.forEach((key, variable) -> out.add(snapshot(key, variable.getValue(), 0)));
        return List.copyOf(out);
    }

    /** How deep a nested map/list is unfolded before it is just printed. */
    private static final int MAX_DEPTH = 3;
    /** How many members of one map/list are shown before the rest is summarised. */
    private static final int MAX_ENTRIES = 100;

    /** The depth and entry caps keep a runaway value from turning the dialog into a wall of text. */
    private static VarSnapshot snapshot(String name, Object value, int depth) {
        if (value == null) {
            return VarSnapshot.scalar(name, "null", "null");
        }
        String type = value.getClass().getSimpleName();

        if (depth < MAX_DEPTH && value instanceof Map<?, ?> map) {
            List<VarSnapshot> entries = new ArrayList<>();
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (entries.size() == MAX_ENTRIES) break;
                entries.add(snapshot(String.valueOf(e.getKey()), e.getValue(), depth + 1));
            }
            return new VarSnapshot(name, type,
                    summary(map.size(), "entr" + (map.size() == 1 ? "y" : "ies")),
                    List.copyOf(entries));
        }

        if (depth < MAX_DEPTH && value instanceof Iterable<?> iterable) {
            List<VarSnapshot> entries = new ArrayList<>();
            int i = 0;
            for (Object item : iterable) {
                if (entries.size() == MAX_ENTRIES) break;
                entries.add(snapshot("[" + (i++) + "]", item, depth + 1));
            }
            return new VarSnapshot(name, type,
                    summary(i, "item" + (i == 1 ? "" : "s")), List.copyOf(entries));
        }

        return VarSnapshot.scalar(name, type, RunInstanceJson.display(value));
    }

    private static String summary(int size, String noun) {
        String text = size + " " + noun;
        return size > MAX_ENTRIES ? text + " (first " + MAX_ENTRIES + " shown)" : text;
    }
}
