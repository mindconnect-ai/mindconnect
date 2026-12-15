package ai.mindconnect.agent.chat.ui.tool;

import ai.mindconnect.agent.chat.ui.component.ChatSubAgentTestComponent;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.TurnHandle;
import ai.mindconnect.agent.session.port.in.TurnListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;

/**
 * Chat UI: runs one message through a sub-agent in a throwaway child session of the chat, waits for it to
 * stand still and deletes the session again.
 */
public final class SubAgentTest {

    private static final Logger log = LoggerFactory.getLogger(SubAgentTest.class);
    private static final Duration TIMEOUT = Duration.ofMinutes(3);

    private final ManagementRuntime management;

    public SubAgentTest(ManagementRuntime management) {
        this.management = management;
    }

    public ChatSubAgentTestComponent.Result run(ManagedSession chat, ManagedAgent def, String message) {
        long start = System.currentTimeMillis();
        ManagedSessionHandle test = null;
        try {
            SessionSpec spec = def.sessionSpec(chat.userId()).childOf(chat.id())
                    .withDirectories(chat.directories());
            test = management.openSession(spec);
            test.rename("Test: " + def.definition().name());
            TurnHandle turn = test.submit(SessionTurnRequest.text(message), TurnListener.NOBODY);
            Turn stood = turn.awaitStandstill(TIMEOUT);
            if (!stood.standsStill()) {
                turn.cancel();
                return ChatSubAgentTestComponent.Result.failed(
                        "No answer within " + TIMEOUT.toMinutes() + " minutes.", System.currentTimeMillis() - start);
            }
            if (stood.waitsForAnswer()) {
                return ChatSubAgentTestComponent.Result.asked(stood.interruptions(), System.currentTimeMillis() - start);
            }
            return ChatSubAgentTestComponent.Result.answered(stood.answered().text(), System.currentTimeMillis() - start);
        } catch (RuntimeException e) {
            if (Thread.currentThread().isInterrupted()) {
                if (test != null) test.cancel();
                return ChatSubAgentTestComponent.Result.failed("Interrupted", System.currentTimeMillis() - start);
            }
            log.warn("Sub-agent test of '{}' failed: {}", def.definition().name(), e.getMessage());
            return ChatSubAgentTestComponent.Result.failed(e.getMessage(), System.currentTimeMillis() - start);
        } finally {
            if (test != null) {
                delete(test);
            }
        }
    }

    private static void delete(ManagedSessionHandle test) {
        try {
            test.delete();
        } catch (RuntimeException e) {
            log.warn("Could not delete test session {}: {}", test.sessionId(), e.getMessage());
        }
    }
}
