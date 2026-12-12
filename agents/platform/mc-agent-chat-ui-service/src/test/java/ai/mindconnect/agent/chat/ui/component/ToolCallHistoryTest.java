package ai.mindconnect.agent.chat.ui.component;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class ToolCallHistoryTest {

    /** No sub-sessions resolve: the card is built from the call alone. */
    private final ToolCallHistory history = new ToolCallHistory(ai.mindconnect.agent.SessionId.of("s1"),
            (callId, input, result) -> List.of(), new JsonMapperFactory(List.of()).create());

    private static final TurnId UNDERWAY = TurnId.of("t1");

    /** The same, on a page drawn while that turn of the session is under way. */
    private final ToolCallHistory underway = new ToolCallHistory(ai.mindconnect.agent.SessionId.of("s1"),
            new MessageListComponent.StoredCallReader() {
                @Override
                public List<TaskCardComponent> cardsFor(String callId, String input, String result) {
                    return List.of();
                }

                @Override
                public boolean underWay(TurnMessage message) {
                    return UNDERWAY.equals(message.turnId());
                }
            }, new JsonMapperFactory(List.of()).create());

    @Test
    void a_finished_batch_of_sub_agents_is_headed_by_the_agents_it_ran() throws Exception {
        List<ManagedMessage> said = List.of(
                message(1, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "run_agents",
                        Map.of("tasks", List.of(Map.of("name", "explorer", "message", "Look."),
                                Map.of("name", "url-reader", "message", "Read."))))))),
                message(2, TurnMessage.toolResult("c1", "run_agents", "## 1. explorer\nNothing.", false)));

        String cards = new ObjectMapper().writeValueAsString(
                history.buildHistoricTaskCards(said, 0, 3).stream().map(TaskCardComponent::render).toList());

        assertThat(cards).contains("explorer, url-reader").doesNotContain("sub-agent");
    }

    @Test
    void a_finished_sub_agent_is_headed_by_its_name() throws Exception {
        List<ManagedMessage> said = List.of(
                message(1, TurnMessage.toolCalls(List.of(ToolCall.of("c1", "run_agent",
                        Map.of("name", "explorer", "message", "Look."))))),
                message(2, TurnMessage.toolResult("c1", "run_agent", "Nothing.", false)));

        String cards = new ObjectMapper().writeValueAsString(
                history.buildHistoricTaskCards(said, 0, 3).stream().map(TaskCardComponent::render).toList());

        assertThat(cards).contains("↳ explorer").doesNotContain("sub-agent");
    }

    @Test
    void a_sub_agent_called_under_an_alias_is_headed_by_its_name_whatever_the_agent_binds_today() throws Exception {
        List<ManagedMessage> said = List.of(
                message(1, TurnMessage.toolCalls(List.of(new ToolCall("c1", "delegate",
                        Map.of("name", "explorer", "message", "Look."), "run_agent")))),
                message(2, TurnMessage.toolResult("c1", "delegate", "Nothing.", false)));

        String cards = new ObjectMapper().writeValueAsString(
                history.buildHistoricTaskCards(said, 0, 3).stream().map(TaskCardComponent::render).toList());

        assertThat(cards).contains("↳ explorer");
    }

    /**
     * A page rendered mid-turn shows each call without a result running, under the node the live
     * stream drew it with, so the result the stream sends lands on it; two calls of one tool are two cards.
     */
    @Test
    void a_call_without_a_result_runs_under_its_live_node_while_the_turn_is_under_way() throws Exception {
        TurnId turn = UNDERWAY;
        List<ManagedMessage> said = List.of(
                message(1, TurnMessage.toolCalls(List.of(
                        ToolCall.of("c1", "bash", Map.of("command", "sleep 25")),
                        ToolCall.of("c2", "bash", Map.of("command", "sleep 5")))).inTurn(turn)),
                message(2, TurnMessage.toolResult("c2", "bash", "slept", false).inTurn(turn)));

        List<TaskCardComponent> cards = underway.buildHistoricTaskCards(said, 0, 3);

        assertThat(cards).hasSize(2);
        assertThat(cards.get(0).id()).isEqualTo(ToolCallHistory.runningCallNodeId(turn, "c1"));
        assertThat(new ObjectMapper().writeValueAsString(cards.get(0).render())).contains("sleep 25", "running");
        assertThat(new ObjectMapper().writeValueAsString(cards.get(1).render())).contains("slept");
    }

    /** Without a turn under way such a call runs no more: it is not drawn as running. */
    @Test
    void a_call_without_a_result_is_not_drawn_running_when_no_turn_is_under_way() {
        List<ManagedMessage> said = List.of(message(1, TurnMessage.toolCalls(List.of(
                ToolCall.of("c1", "bash", Map.of("command", "sleep 25"))))));

        assertThat(history.buildHistoricTaskCards(said, 0, 2)).isEmpty();
    }

    /** A call an earlier turn left without a result runs no more, though another turn is under way now. */
    @Test
    void a_call_an_ended_turn_left_without_a_result_is_not_drawn_running_while_a_later_turn_is_under_way()
            throws Exception {
        TurnId earlier = TurnId.of("t0");
        List<ManagedMessage> said = List.of(
                message(1, TurnMessage.toolCalls(List.of(
                        ToolCall.of("c1", "bash", Map.of("command", "sleep 25")))).inTurn(earlier)),
                message(2, TurnMessage.toolCalls(List.of(
                        ToolCall.of("c2", "bash", Map.of("command", "sleep 5")))).inTurn(UNDERWAY)));

        List<TaskCardComponent> cards = underway.buildHistoricTaskCards(said, 0, 3);

        assertThat(cards).extracting(TaskCardComponent::id)
                .containsExactly(ToolCallHistory.runningCallNodeId(UNDERWAY, "c2"));
        assertThat(new ObjectMapper().writeValueAsString(cards.getFirst().render())).contains("sleep 5")
                .doesNotContain("sleep 25");
    }

    private static ManagedMessage message(int sequence, TurnMessage message) {
        return new ManagedMessage("m" + sequence, sequence, Instant.EPOCH, message, OptionalLong.empty(), OptionalInt.empty());
    }
}
