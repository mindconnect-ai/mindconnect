package ai.mindconnect.workflow.admin.ui;

import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.workflow.domain.WorkflowData;
import ai.mindconnect.workflow.persist.WorkflowInstanceSnapshot;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static ai.mindconnect.workflow.admin.ui.WorkflowAdminAddress.BASE;

/** Workflow admin UI: the streamed runs in flight and recently finished, by a generated run id; once more than fifty are kept, the finished ones are dropped. Parking a run answers with its live page, whose stream entry starts it. */
final class LiveRunRegistry {

    private static final int KEPT_BEFORE_FINISHED_ARE_DROPPED = 50;

    private final Map<String, LiveRun> liveRuns = new ConcurrentHashMap<>();

    Optional<LiveRun> find(String runId) {
        return Optional.ofNullable(liveRuns.get(runId));
    }

    UiPage park(String wf, WorkflowData data, Map<String, Object> typed, boolean persist,
                WorkflowInstanceSnapshot snapshotToResume) {
        String runId = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        LiveRun run = new LiveRun(wf, data, typed, persist, snapshotToResume, "wf-run-live-" + runId);
        liveRuns.put(runId, run);
        if (liveRuns.size() > KEPT_BEFORE_FINISHED_ARE_DROPPED) {
            liveRuns.entrySet().removeIf(e -> e.getValue().isOver());
        }
        return page(wf, runId, run);
    }

    UiPage page(String wf, String runId, LiveRun run) {
        String href = BASE + "/" + wf + "/run/live/" + runId;
        UiPage page = UiPage.of(href, run.progress.progressNode());
        page.setActiveStreams(List.of(UiPage.ActiveStream.of(
                run.progress.channelId(), href + "/stream", "Workflow " + wf, href)));
        return page;
    }
}
