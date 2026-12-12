package ai.mindconnect.agent.chat.ui.turn;

import java.util.Map;
import java.util.UUID;

/** Chat UI: one tool or sub-agent card of a turn being drawn, with what its later patches need to know. */
final class LiveTask {

    final String nodeId;
    final String callId;
    final String name;
    final UUID parentTaskId;
    final long startedAt = System.currentTimeMillis();
    Map<String, Object> input;
    boolean done;
    boolean approvalTimedOut;

    LiveTask(String nodeId, String callId, String name, Map<String, Object> input, UUID parentTaskId) {
        this.nodeId = nodeId;
        this.callId = callId;
        this.name = name;
        this.input = input;
        this.parentTaskId = parentTaskId;
    }
}
