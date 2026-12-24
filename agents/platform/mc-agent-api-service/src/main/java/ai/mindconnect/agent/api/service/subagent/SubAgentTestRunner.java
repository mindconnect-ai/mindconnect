package ai.mindconnect.agent.api.service.subagent;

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
 * Runs one message through a sub-agent in a throwaway child session of a chat, waits for it to stand still and
 * deletes the session again. A run that fails is a result, not an exception: whoever tests wants to read why.
 */
public final class SubAgentTestRunner {

    private static final Logger log = LoggerFactory.getLogger(SubAgentTestRunner.class);
    private static final Duration TIMEOUT = Duration.ofMinutes(3);

    private final ManagementRuntime management;

    public SubAgentTestRunner(ManagementRuntime management) {
        this.management = management;
    }

    public SubAgentTestResult run(ManagedSession chat, ManagedAgent def, String message) {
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
                return SubAgentTestResult.failed(
                        "No answer within " + TIMEOUT.toMinutes() + " minutes.", System.currentTimeMillis() - start);
            }
            if (stood.waitsForAnswer()) {
                return SubAgentTestResult.asked(stood.interruptions(), System.currentTimeMillis() - start);
            }
            return SubAgentTestResult.answered(stood.answered().text(), System.currentTimeMillis() - start);
        } catch (RuntimeException e) {
            if (Thread.currentThread().isInterrupted()) {
                if (test != null) test.cancel();
                return SubAgentTestResult.failed("Interrupted", System.currentTimeMillis() - start);
            }
            log.warn("Sub-agent test of '{}' failed: {}", def.definition().name(), e.getMessage());
            return SubAgentTestResult.failed(e.getMessage(), System.currentTimeMillis() - start);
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
