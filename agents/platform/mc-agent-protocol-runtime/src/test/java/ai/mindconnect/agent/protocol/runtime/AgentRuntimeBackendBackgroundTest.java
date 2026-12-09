package ai.mindconnect.agent.protocol.runtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.protocol.Response;
import ai.mindconnect.agent.protocol.ResponseStatus;
import ai.mindconnect.agent.protocol.Session;
import ai.mindconnect.agent.protocol.api.ResponseRequest;
import ai.mindconnect.agent.protocol.item.ConversationItem;
import ai.mindconnect.agent.protocol.item.ConversationItemRecord;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;

/**
 * A response waits only when its own turn waits: a sub-agent in the background that asks for an
 * approval while the turn runs on leaves the response to end with the turn's answer.
 */
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class AgentRuntimeBackendBackgroundTest {

    private static final String ECHO = "guarded_echo";
    private static final String LEADS = "You delegate.";
    private static final String OPERATES = "You operate.";

    private final BackendFixture fixture = new BackendFixture(List.of(new Tool() {
        @Override
        public ToolDefinition definition() {
            return new ToolDefinition(ECHO, "Echoes the text.", Map.of("type", "object"));
        }

        @Override
        public ToolOutput execute(ToolCall call) {
            return ToolOutput.ok("ECHO");
        }
    }));

    @AfterEach
    void tearDown() {
        fixture.close();
    }

    @Test
    void a_background_sub_agent_that_asks_does_not_settle_the_response_of_the_turn_above_it() throws Exception {
        fixture.agent(AgentDefinition.builder()
                .name("operator")
                .description("Operates.")
                .instructions(OPERATES)
                .model("any")
                .toolBindings(List.of(new ToolBinding(ECHO, false, Map.of("needsApproval", true))))
                .maxRounds(5)
                .build());
        fixture.agent(AgentDefinition.builder()
                .name("lead")
                .description("Delegates.")
                .instructions(LEADS)
                .model("any")
                .maxRounds(5)
                .subAgents(List.of("operator"))
                .build());
        AgentRuntimeBackend backend = fixture.backend(() -> UserId.of("alice"));
        Session session = backend.sessions().open("lead");
        CompletableFuture<Void> operatorWaits = new CompletableFuture<>();
        try (Subscription watching = fixture.registry().get(SessionService.class).listen(
                SessionId.of(session.id()), tellingWhenAnotherSessionWaits(session, operatorWaits))) {
            fixture.says(LEADS, () -> TurnMessage.toolCalls(List.of(ToolCall.of("c1", "run_agent",
                    Map.of("name", "operator", "message", "Echo it.", "background", true)))));
            fixture.says(OPERATES, () -> TurnMessage.toolCalls(List.of(ToolCall.of("b1", ECHO, Map.of()))));
            // The lead answers only once its sub-agent waits for the approval.
            fixture.says(LEADS, () -> {
                operatorWaits.join();
                return TurnMessage.assistant("Started it.");
            });

            Response response = backend.responses().create(ResponseRequest.text(session.id(), "Have it echoed."));

            assertThat(operatorWaits).isDone();
            assertThat(response.status()).isEqualTo(ResponseStatus.COMPLETED);
            assertThat(response.outputText()).isEqualTo("Started it.");
        }
    }

    @Test
    void a_response_whose_turn_waits_lists_only_what_its_turn_waits_for() throws Exception {
        ToolBinding asking = new ToolBinding(ECHO, false, Map.of("needsApproval", true));
        fixture.agent(AgentDefinition.builder()
                .name("operator")
                .description("Operates.")
                .instructions(OPERATES)
                .model("any")
                .toolBindings(List.of(asking))
                .maxRounds(5)
                .build());
        fixture.agent(AgentDefinition.builder()
                .name("lead")
                .description("Delegates.")
                .instructions(LEADS)
                .model("any")
                .toolBindings(List.of(asking))
                .maxRounds(5)
                .subAgents(List.of("operator"))
                .build());
        AgentRuntimeBackend backend = fixture.backend(() -> UserId.of("alice"));
        Session session = backend.sessions().open("lead");
        CompletableFuture<Void> operatorWaits = new CompletableFuture<>();
        try (Subscription watching = fixture.registry().get(SessionService.class).listen(
                SessionId.of(session.id()), tellingWhenAnotherSessionWaits(session, operatorWaits))) {
            fixture.says(LEADS, () -> TurnMessage.toolCalls(List.of(ToolCall.of("c1", "run_agent",
                    Map.of("name", "operator", "message", "Echo it.", "background", true)))));
            fixture.says(OPERATES, () -> TurnMessage.toolCalls(List.of(ToolCall.of("b1", ECHO, Map.of()))));
            // The lead asks for its own call only once its sub-agent in the background has asked.
            fixture.says(LEADS, () -> {
                operatorWaits.join();
                return TurnMessage.toolCalls(List.of(ToolCall.of("c2", ECHO, Map.of())));
            });

            Response response = backend.responses().create(ResponseRequest.text(session.id(), "Echo, both of you."));

            assertThat(response.status()).isEqualTo(ResponseStatus.INCOMPLETE);
            assertThat(response.output()).extracting(ConversationItemRecord::item)
                    .filteredOn(ConversationItem.InterruptionRequest.class::isInstance)
                    .extracting(item -> ((ConversationItem.InterruptionRequest) item).requestId())
                    .containsExactly("c2");
        }
    }

    /** Hears the session tree and completes {@code waits} once a turn of a session beneath {@code lead} waits. */
    private static SessionListener tellingWhenAnotherSessionWaits(Session lead, CompletableFuture<Void> waits) {
        return new SessionListener() {
            @Override
            public void event(TurnEvent event) {
                if (event.is(EventType.WAITING) && !event.sessionId().value().equals(lead.id())) {
                    waits.complete(null);
                }
            }

            @Override
            public void session(SessionLifecycleEvent event) {
            }
        };
    }
}
