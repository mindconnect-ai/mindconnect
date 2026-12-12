package ai.mindconnect.agent.chat.ui.turn;

import ai.mindconnect.agent.chat.ui.component.TaskCardComponent;

/**
 * Chat UI: the thinking card of one stretch of reasoning in one scope of a turn being drawn, its deltas
 * folded so a body patch goes out at most every {@value #PUBLISH_INTERVAL_MS} ms.
 */
final class LiveThinking {

    private static final long PUBLISH_INTERVAL_MS = 120;

    private final String scopeKey;
    private final String scope;
    private final StringBuilder text = new StringBuilder();
    private String nodeId;
    private long startedAt;
    private long lastPublishedAt;

    LiveThinking(String scopeKey, String scope) {
        this.scopeKey = scopeKey;
        this.scope = scope;
    }

    String scope() {
        return scope;
    }

    boolean open() {
        return nodeId != null;
    }

    String nodeId() {
        return nodeId;
    }

    String text() {
        return text.toString();
    }

    String start() {
        nodeId = "task-think-" + scopeKey + "-" + TurnPatchPublisher.liveNodeKey();
        startedAt = System.currentTimeMillis();
        lastPublishedAt = startedAt;
        text.setLength(0);
        return nodeId;
    }

    boolean append(String delta) {
        text.append(delta);
        long now = System.currentTimeMillis();
        if (now - lastPublishedAt < PUBLISH_INTERVAL_MS) return false;
        lastPublishedAt = now;
        return true;
    }

    TaskCardComponent close() {
        var card = TaskCardComponent.doneThinking(nodeId, text.toString(), System.currentTimeMillis() - startedAt);
        nodeId = null;
        return card;
    }
}
