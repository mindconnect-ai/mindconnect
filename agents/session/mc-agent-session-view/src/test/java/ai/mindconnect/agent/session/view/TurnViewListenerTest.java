package ai.mindconnect.agent.session.view;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.Subscription;

/** A listener given with a turn that has no id yet is handed the turn's views, with the turn's id and place. */
class TurnViewListenerTest {

    private static final SessionId SESSION = SessionId.of("s1");
    private static final TurnId TURN = TurnId.of("t1");
    private static final TurnId SUB_TURN = TurnId.of("t2");

    private final List<TurnEventView> shown = new ArrayList<>();

    @Test
    void the_events_and_pieces_of_the_turn_and_of_those_under_it_come_as_views_in_order() {
        TurnViewListener listener = new TurnViewListener() {
            @Override
            protected void view(TurnEventView view) {
                shown.add(view);
            }
        };

        listener.onListening(TURN, () -> { });
        listener.onEvent(event(TURN, new TurnStreamEvent.AskingLlm()));
        listener.onDelta(new TurnDelta(TurnDelta.Kind.TEXT, SESSION, TURN, Optional.empty(), "Hi"));
        listener.onDelta(new TurnDelta(TurnDelta.Kind.TEXT, SESSION, SUB_TURN, Optional.of(TURN), "Ho"));

        String task = UUID.nameUUIDFromBytes("t2".getBytes(StandardCharsets.UTF_8)).toString();
        assertThat(shown).containsExactly(new TurnEventView.AskingLlm(), new TurnEventView.TextDelta("Hi"),
                new TurnEventView.SubAgentEvent(task, new TurnEventView.TextDelta("Ho")));
    }

    @Test
    void what_no_client_is_shown_is_passed_by() {
        TurnViewListener listener = new TurnViewListener() {
            @Override
            protected void view(TurnEventView view) {
                shown.add(view);
            }
        };

        listener.onListening(TURN, () -> { });
        listener.onEvent(event(TURN, new SessionStreamEvent.Waiting()));

        assertThat(shown).isEmpty();
    }

    @Test
    void a_subclass_that_wants_its_turn_and_its_place_takes_them_where_it_is_told_them() {
        List<Object> given = new ArrayList<>();
        Subscription place = () -> { };
        TurnViewListener listener = new TurnViewListener() {
            @Override
            public void onListening(TurnId turnId, Subscription place) {
                super.onListening(turnId, place);
                given.addAll(List.of(turnId, place));
            }

            @Override
            protected void view(TurnEventView view) {
                shown.add(view);
            }
        };

        listener.onListening(TURN, place);
        listener.onEvent(event(TURN, new TurnStreamEvent.AskingLlm()));

        assertThat(given).containsExactly(TURN, place);
        assertThat(shown).containsExactly(new TurnEventView.AskingLlm());
    }

    private static TurnEvent event(TurnId turnId, StreamEvent event) {
        return TurnEvent.of(SESSION, Optional.of(turnId), Optional.empty(), event);
    }
}
