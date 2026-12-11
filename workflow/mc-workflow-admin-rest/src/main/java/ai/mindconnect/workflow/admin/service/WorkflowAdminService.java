package ai.mindconnect.workflow.admin.service;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.admin.run.RunCheck;
import ai.mindconnect.workflow.admin.run.WorkflowRunService;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.edit.StepNames;
import ai.mindconnect.workflow.execution.WorkflowEventListener;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The one place workflow-admin operations live, so the admin UI and the external
 * REST API share the same rules and cannot drift apart.
 */
public class WorkflowAdminService {

    /** List row: id is the storage key, name the definition's own name (id when unnamed). */
    public record WorkflowInfo(String id, String name, int steps) {}

    private final WorkflowDataRepository store;
    private final WorkflowInstanceRepository workflowInstanceRepository;
    private final WorkflowRunService runService;
    private final RunCheck runCheck;

    public WorkflowAdminService(WorkflowDataRepository store, WorkflowInstanceRepository workflowInstanceRepository,
                                JsonMapperFactory json) {
        this(store, workflowInstanceRepository, null, RunCheck.NONE, json);
    }

    /**
     * @param environment what a run's {@code env} variable holds; the process environment when null
     * @param runCheck    what the host asks before a stored workflow runs or resumes
     * @param json        the host's mapper factory, which a run's trace is written with
     */
    public WorkflowAdminService(WorkflowDataRepository store, WorkflowInstanceRepository workflowInstanceRepository,
                                Supplier<Map<String, String>> environment, RunCheck runCheck,
                                JsonMapperFactory json) {
        this.store = store;
        this.workflowInstanceRepository = workflowInstanceRepository;
        this.runService = new WorkflowRunService(workflowInstanceRepository, environment, json);
        this.runCheck = runCheck;
    }

    /** Optionally filtered by a case-insensitive match on id or name. */
    public List<WorkflowInfo> list(String query) {
        String needle = query == null || query.isBlank() ? null : query.toLowerCase();
        return store.listIds().stream()
                .map(id -> {
                    WorkflowData wf = store.findById(id).orElse(null);
                    String name = wf != null && wf.getName() != null && !wf.getName().isBlank()
                            ? wf.getName() : id;
                    int steps = wf != null && wf.getSteps() != null ? wf.getSteps().size() : 0;
                    return new WorkflowInfo(id, name, steps);
                })
                .filter(info -> needle == null
                        || info.id().toLowerCase().contains(needle)
                        || info.name().toLowerCase().contains(needle))
                .toList();
    }

    public Optional<WorkflowData> find(String id) {
        return store.findById(id);
    }

    /**
     * Loads a workflow and gives every step a unique, readable name, persisted, so
     * a hand-written file's unnamed or duplicate steps become addressable.
     */
    public WorkflowData require(String id) {
        WorkflowData data = store.findById(id).orElseThrow(() -> new NoSuchWorkflowException(id));
        if (StepNames.ensureUnique(data)) {
            store.save(id, data);
        }
        return data;
    }

    public boolean exists(String id) {
        return store.exists(id);
    }

    public void save(String id, WorkflowData wf) {
        store.save(id, wf);
    }

    public boolean delete(String id) {
        return store.delete(id);
    }

    /**
     * Runs {@code wf}, stored under {@code id}, where the host's {@link RunCheck} lets it — the admin UI's and
     * the REST API's runs alike. Persists the instance always on a halt, and on a finished run when
     * {@code persist} is set.
     */
    public WorkflowRunService.RunReport run(String id, WorkflowData wf, Map<String, Object> params,
                                            WorkflowEventListener extraListener, boolean persist) {
        runCheck.require(id);
        return runService.run(wf, params, extraListener, persist);
    }

    /** Resumes as {@link #run} runs, where the {@link RunCheck} lets it. Overwrites the instance in place. */
    public WorkflowRunService.RunReport resume(String id, WorkflowData wf, WorkflowInstanceSnapshot snapshot,
                                               Map<String, Object> params,
                                               WorkflowEventListener extraListener) {
        runCheck.require(id);
        return runService.resume(wf, snapshot, params, extraListener);
    }

    public WorkflowRunService.RunReport resume(String id, WorkflowData wf, WorkflowInstanceSnapshot snapshot,
                                               Map<String, Object> params) {
        runCheck.require(id);
        return runService.resume(wf, snapshot, params);
    }

    /** The run a stored instance describes, rendered like the run that produced it. */
    public WorkflowRunService.RunReport traceReport(WorkflowInstanceSnapshot snapshot) {
        return runService.traceReport(snapshot);
    }

    public List<WorkflowInstanceSnapshot> instancesOf(String workflowId) {
        return workflowInstanceRepository.findByWorkflow(workflowId);
    }

    public Optional<WorkflowInstanceSnapshot> instance(String instanceId) {
        return workflowInstanceRepository.findById(instanceId);
    }

    public boolean deleteInstance(String instanceId) {
        return workflowInstanceRepository.delete(instanceId);
    }

    public WorkflowInstanceSnapshot requireInstance(String instanceId) {
        return workflowInstanceRepository.findById(instanceId)
                .orElseThrow(() -> new NoSuchInstanceException(instanceId));
    }

    /** Resume paths only: a finished instance is history, not a suspension. */
    public WorkflowInstanceSnapshot requireHalted(String instanceId) {
        WorkflowInstanceSnapshot snapshot = requireInstance(instanceId);
        if (statusOf(snapshot) != WorkflowInstanceSnapshot.Status.HALTED) {
            throw new NoSuchInstanceException(instanceId);
        }
        return snapshot;
    }

    /** A null status reads as HALTED. */
    public static WorkflowInstanceSnapshot.Status statusOf(WorkflowInstanceSnapshot snapshot) {
        return snapshot.getStatus() == null
                ? WorkflowInstanceSnapshot.Status.HALTED : snapshot.getStatus();
    }
}
