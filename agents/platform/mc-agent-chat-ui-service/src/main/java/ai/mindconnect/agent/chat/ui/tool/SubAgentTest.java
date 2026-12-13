package ai.mindconnect.agent.chat.ui.tool;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.SessionTurnService;
import ai.mindconnect.agent.chat.ui.component.ChatSubAgentTestComponent;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.PluginRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.List;

/**
 * Chat UI: runs one message through a sub-agent in a throwaway child session of the chat, waits for it to
 * stand still and deletes the session again.
 */
public final class SubAgentTest {

    private static final Logger log = LoggerFactory.getLogger(SubAgentTest.class);
    private static final Duration TIMEOUT = Duration.ofMinutes(3);

    private final SessionManagement sessionManagement;
    private final SessionTurnService sessionTurnService;
    private final PluginRegistry registry;

    public SubAgentTest(SessionManagement sessionManagement, SessionTurnService sessionTurnService, PluginRegistry registry) {
        this.sessionManagement = sessionManagement;
        this.sessionTurnService = sessionTurnService;
        this.registry = registry;
    }

    public ChatSubAgentTestComponent.Result run(ManagedSession chat, ManagedAgent def, String message) {
        long start = System.currentTimeMillis();
        ManagedSession test = null;
        try {
            SessionSpec spec = def.sessionSpec(chat.userId()).childOf(chat.id())
                    .withDirectories(chat.directories());
            test = sessionManagement.createSession(spec);
            sessionManagement.rename(test.id(), "Test: " + def.definition().name());
            TurnId turn = sessionTurnService.submit(test.id(), List.of(new ContentPart.Text(message)), TurnListener.NOBODY);
            Turn stood = registry.get(TurnService.class).awaitStandstill(turn, TIMEOUT);
            if (!stood.standsStill()) {
                sessionTurnService.cancel(test.id());
                return ChatSubAgentTestComponent.Result.failed(
                        "No answer within " + TIMEOUT.toMinutes() + " minutes.", System.currentTimeMillis() - start);
            }
            if (stood.waitsForAnswer()) {
                return ChatSubAgentTestComponent.Result.asked(stood.interruptions(), System.currentTimeMillis() - start);
            }
            return ChatSubAgentTestComponent.Result.answered(stood.answered().text(), System.currentTimeMillis() - start);
        } catch (RuntimeException e) {
            if (Thread.currentThread().isInterrupted()) {
                if (test != null) sessionTurnService.cancel(test.id());
                return ChatSubAgentTestComponent.Result.failed("Interrupted", System.currentTimeMillis() - start);
            }
            log.warn("Sub-agent test of '{}' failed: {}", def.definition().name(), e.getMessage());
            return ChatSubAgentTestComponent.Result.failed(e.getMessage(), System.currentTimeMillis() - start);
        } finally {
            if (test != null) {
                deleteWithSubSessions(test.id());
            }
        }
    }

    private void deleteWithSubSessions(SessionId sessionId) {
        for (ManagedSession child : sessionManagement.getChildSessions(sessionId)) {
            deleteWithSubSessions(child.id());
        }
        try {
            sessionManagement.delete(sessionId);
        } catch (RuntimeException e) {
            log.warn("Could not delete test session {}: {}", sessionId, e.getMessage());
        }
    }
}
