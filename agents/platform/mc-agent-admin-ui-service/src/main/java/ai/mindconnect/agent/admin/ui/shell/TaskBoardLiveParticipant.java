package ai.mindconnect.agent.admin.ui.shell;

import java.util.Optional;
import java.util.function.Function;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.task.TaskMonitor;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.ui.shared.LivePage;
import ai.mindconnect.agent.ui.shared.LiveParticipant;
import ai.mindconnect.agent.ui.shared.LiveRequest;
import ai.mindconnect.agent.ui.shared.LiveSubscription;
import ai.mindconnect.channel.Subscription;

/**
 * Admin UI shell: the task badge and board of every open page, drawn again for its viewer whenever a task moves;
 * the board is that of the namespace the viewer chose last, or else of the one the page was opened in.
 */
public final class TaskBoardLiveParticipant implements LiveParticipant {

    private final TaskMonitor taskMonitor;
    private final Function<UserId, Optional<Namespace>> lastChosenNamespaceOfViewer;

    public TaskBoardLiveParticipant(TaskMonitor taskMonitor,
                                    Function<UserId, Optional<Namespace>> lastChosenNamespaceOfViewer) {
        this.taskMonitor = taskMonitor;
        this.lastChosenNamespaceOfViewer = lastChosenNamespaceOfViewer;
    }

    @Override
    public LiveSubscription attach(LiveRequest request, LivePage page) {
        UserId viewer = request.user();
        Subscription subscription = taskMonitor.subscribe(event -> {
            try {
                Namespace boardNamespace = lastChosenNamespaceOfViewer.apply(viewer)
                        .orElse(request.scope().namespace());
                page.patch(TaskMonitorComponent.livePatch(
                        taskMonitor.seenBy(event.value(), viewer, boardNamespace), viewer.value()));
            } catch (RuntimeException e) {
                page.end(e);
            }
        });
        return subscription::close;
    }
}
