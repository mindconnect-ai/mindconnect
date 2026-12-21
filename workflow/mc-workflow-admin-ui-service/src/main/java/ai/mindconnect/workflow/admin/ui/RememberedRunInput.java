package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.schema.Schema;
import ai.mindconnect.workflow.admin.service.WorkflowAdminService;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;
import ai.mindconnect.workflow.run.WorkflowRunner;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Workflow admin UI: what was last typed into each workflow's run form, kept while the application runs; after a restart the newest kept run's values for the declared parameters fill the gap. */
final class RememberedRunInput {

    private final WorkflowAdminService service;
    private final Map<String, Map<String, String>> lastRunInputs = new ConcurrentHashMap<>();

    RememberedRunInput(WorkflowAdminService service) {
        this.service = service;
    }

    void remember(String wf, Map<String, Object> submitted) {
        Map<String, String> remembered = new LinkedHashMap<>();
        submitted.forEach((k, v) -> { if (v != null) remembered.put(k, String.valueOf(v)); });
        lastRunInputs.put(wf, remembered);
    }

    Map<String, String> of(String wf, WorkflowData data) {
        Map<String, String> remembered = lastRunInputs.get(wf);
        if (remembered != null) {
            return remembered;
        }
        Schema params = data.getParams();
        if (params == null || params.getProperties() == null || params.getProperties().isEmpty()) {
            return Map.of();
        }
        Map<String, String> fromRecord = new LinkedHashMap<>();
        List<WorkflowInstanceSnapshot> records = service.instancesOf(wf);
        if (!records.isEmpty()) {
            WorkflowRunner.RunReport report = service.traceReport(records.get(0));
            if (report.scope() != null && report.scope().variables() != null) {
                for (WorkflowRunner.VarSnapshot var : report.scope().variables()) {
                    if (params.getProperties().containsKey(var.name()) && var.value() != null) {
                        fromRecord.put(var.name(), var.value());
                    }
                }
            }
        }
        return fromRecord;
    }
}
