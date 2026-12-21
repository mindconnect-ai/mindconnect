package ai.mindconnect.workflow.admin.service;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.workflow.admin.run.RunCheck;
import ai.mindconnect.workflow.persistence.run.WorkflowRunService;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.edit.StepNames;
import ai.mindconnect.workflow.execution.WorkflowEventListener;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;
import ai.mindconnect.workflow.run.WorkflowRunRequest;
import ai.mindconnect.workflow.run.WorkflowRunner;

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
    private final WorkflowRunner runner;
    private final RunCheck runCheck;

    /**
     * For a host without a runtime: the runs are made here and kept in {@code workflowInstanceRepository}.
     *
     * @param environment what a run's {@code env} variable holds; the process environment when null
     * @param runCheck    what the host asks of a stored workflow's runs: whether one may start, be seen or be deleted
     * @param json        the host's mapper factory, which a run's trace is written with
     */
    public WorkflowAdminService(WorkflowDataRepository store, WorkflowInstanceRepository workflowInstanceRepository,
                                Supplier<Map<String, String>> environment, RunCheck runCheck,
                                JsonMapperFactory json) {
        this(store, workflowInstanceRepository,
                new WorkflowRunService(workflowInstanceRepository, environment, json), runCheck);
    }

    /**
     * On a runtime's runner — {@code registry.get(WorkflowRunner.class)} —, which keeps its runs in
     * {@code workflowInstanceRepository}.
     *
     * @param runCheck what the host asks of a stored workflow's runs: whether one may start, and for whom
     */
    public WorkflowAdminService(WorkflowDataRepository store, WorkflowInstanceRepository workflowInstanceRepository,
                                WorkflowRunner runner, RunCheck runCheck) {
        this.store = store;
        this.workflowInstanceRepository = workflowInstanceRepository;
        this.runner = runner;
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
     * Loads a workflow and gives every step a unique, readable name, so a hand-written file's unnamed or
     * duplicate steps become addressable. Only in memory: reading writes nothing, and the names are kept with
     * the next save of the workflow.
     */
    public WorkflowData require(String id) {
        WorkflowData data = store.findById(id).orElseThrow(() -> new NoSuchWorkflowException(id));
        StepNames.ensureUnique(data);
        return data;
    }

    public boolean exists(String id) {
        return store.exists(id);
    }

    public void save(String id, WorkflowData wf) {
        store.save(id, wf);
    }

    /**
     * Deletes the workflow and, once it is gone, every run that names it — whoever started them — so that a
     * later workflow stored under the same id inherits none. An older run, known only by a workflow's name, may
     * be another workflow's and stays.
     *
     * @return {@code false} for a workflow that was not there, whose runs are left alone
     */
    public boolean delete(String id) {
        if (!store.delete(id)) {
            return false;
        }
        workflowInstanceRepository.findByWorkflow(id).stream()
                .filter(run -> id.equals(run.getWorkflowId()))
                .forEach(run -> workflowInstanceRepository.delete(run.getInstanceId()));
        return true;
    }

    /**
     * Runs {@code wf}, stored under {@code id}, where the host's {@link RunCheck} lets it — the admin UI's and
     * the REST API's runs alike. Persists the instance always on a halt, and on a finished run when
     * {@code persist} is set.
     */
    public WorkflowRunner.RunReport run(String id, WorkflowData wf, Map<String, Object> params,
                                            WorkflowEventListener extraListener, boolean persist) {
        runCheck.require(id);
        return runner.run(WorkflowRunRequest.of(id, wf).withParams(params).withStartedBy(runCheck.caller())
                .withListener(extraListener).withPersist(persist));
    }

    /**
     * Resumes as {@link #run} runs, where the {@link RunCheck} lets it and the store lets the run be seen. Overwrites the
     * instance in place.
     *
     * @throws NoSuchInstanceException for a run that may not be seen, or is of another workflow than {@code id}
     */
    public WorkflowRunner.RunReport resume(String id, WorkflowData wf, WorkflowInstanceSnapshot snapshot,
                                               Map<String, Object> params,
                                               WorkflowEventListener extraListener) {
        runCheck.require(id);
        if (ofAnother(id, snapshot) || workflowInstanceRepository.findById(snapshot.getInstanceId()).isEmpty()) {
            throw new NoSuchInstanceException(snapshot.getInstanceId());
        }
        return runner.resume(WorkflowRunRequest.of(id, wf).withParams(params).withListener(extraListener), snapshot);
    }

    public WorkflowRunner.RunReport resume(String id, WorkflowData wf, WorkflowInstanceSnapshot snapshot,
                                               Map<String, Object> params) {
        return resume(id, wf, snapshot, params, null);
    }

    /** The run a stored instance describes, rendered like the run that produced it. */
    public WorkflowRunner.RunReport traceReport(WorkflowInstanceSnapshot snapshot) {
        return runner.traceReport(snapshot);
    }

    /** The runs of the workflow stored under {@code workflowId} that the store lets be seen. */
    public List<WorkflowInstanceSnapshot> instancesOf(String workflowId) {
        return workflowInstanceRepository.findByWorkflow(workflowId);
    }

    /** The run, where the store lets it be seen; empty where not, as for one that does not exist. */
    public Optional<WorkflowInstanceSnapshot> instance(String instanceId) {
        return workflowInstanceRepository.findById(instanceId);
    }

    /**
     * Deletes a run that may be seen, where the store lets it be deleted.
     *
     * @return {@code false} for a run that does not exist or may not be seen
     */
    public boolean deleteInstance(String instanceId) {
        return workflowInstanceRepository.delete(instanceId);
    }

    /**
     * Deletes a run as {@link #deleteInstance(String)} does, asked for under the workflow {@code workflowId}.
     *
     * @return {@code false} also for a run of another workflow
     */
    public boolean deleteInstance(String workflowId, String instanceId) {
        Optional<WorkflowInstanceSnapshot> found = workflowInstanceRepository.findById(instanceId);
        if (found.isPresent() && ofAnother(workflowId, found.get())) {
            return false;
        }
        return deleteInstance(instanceId);
    }

    public WorkflowInstanceSnapshot requireInstance(String instanceId) {
        return instance(instanceId).orElseThrow(() -> new NoSuchInstanceException(instanceId));
    }

    /**
     * The run, asked for under the workflow {@code workflowId}.
     *
     * @throws NoSuchInstanceException also for a run of another workflow
     */
    public WorkflowInstanceSnapshot requireInstance(String workflowId, String instanceId) {
        WorkflowInstanceSnapshot snapshot = requireInstance(instanceId);
        if (ofAnother(workflowId, snapshot)) {
            throw new NoSuchInstanceException(instanceId);
        }
        return snapshot;
    }

    /** A run belongs to its own workflow alone; an older one, naming none, to the one the caller says. */
    private static boolean ofAnother(String workflowId, WorkflowInstanceSnapshot snapshot) {
        return snapshot.getWorkflowId() != null && !snapshot.getWorkflowId().equals(workflowId);
    }

    /** Resume paths only: a finished instance is history, not a suspension. */
    public WorkflowInstanceSnapshot requireHalted(String instanceId) {
        return halted(requireInstance(instanceId));
    }

    /**
     * The halted run, asked for under the workflow {@code workflowId}.
     *
     * @throws NoSuchInstanceException also for a run of another workflow
     */
    public WorkflowInstanceSnapshot requireHalted(String workflowId, String instanceId) {
        return halted(requireInstance(workflowId, instanceId));
    }

    private static WorkflowInstanceSnapshot halted(WorkflowInstanceSnapshot snapshot) {
        if (statusOf(snapshot) != WorkflowInstanceSnapshot.Status.HALTED) {
            throw new NoSuchInstanceException(snapshot.getInstanceId());
        }
        return snapshot;
    }

    /** A null status reads as HALTED. */
    public static WorkflowInstanceSnapshot.Status statusOf(WorkflowInstanceSnapshot snapshot) {
        return snapshot.getStatus() == null
                ? WorkflowInstanceSnapshot.Status.HALTED : snapshot.getStatus();
    }
}
