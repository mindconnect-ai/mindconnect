package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.voice.protocol.VoiceEvent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The audio of an utterance is held to its limit: a recording that outgrows it is refused once, and
 * the rest of the same recording is dropped until it ends or is cancelled.
 */
class VoiceConversationTest {

    private final List<String> events = new ArrayList<>();

    private final VoiceOutput output = new VoiceOutput() {
        @Override
        public void send(VoiceEvent event) {
            events.add(event instanceof VoiceEvent.Error error ? error.code().name() : event.type());
        }

        @Override
        public void sendAudio(byte[] audio) {
            events.add("audio");
        }
    };

    private final VoiceConversation conversation = new VoiceConversation(
            new VoiceContext(null, null, null, null, null, null, null, null, ScopeSupplier.local(),
                    new VoiceConfig("speech-to-text", "text-to-speech", "de", 4, VoiceConfig.MIN_CONFIDENCE)),
            ScopeSupplier.local().get(), UserId.of("ann"), output);

    @Test
    void the_rest_of_a_recording_that_is_too_long_is_dropped_until_it_ends() {
        conversation.audio(new byte[3]);
        conversation.audio(new byte[3]);
        conversation.audio(new byte[1]);
        conversation.endOfUtterance();

        assertThat(events).as("refused once, and its end runs no turn").containsExactly("UTTERANCE_TOO_LONG");
    }

    @Test
    void the_next_recording_is_taken_again() {
        conversation.audio(new byte[5]);
        conversation.endOfUtterance();

        conversation.audio(new byte[1]);
        conversation.endOfUtterance();

        assertThat(events).as("the next recording reaches the turn, which needs a start first")
                .containsExactly("UTTERANCE_TOO_LONG", "NOT_STARTED");
    }

    @Test
    void cancel_ends_the_dropping_too() {
        conversation.audio(new byte[5]);
        conversation.cancel();

        conversation.audio(new byte[1]);
        conversation.endOfUtterance();

        assertThat(events).containsExactly("UTTERANCE_TOO_LONG", "NOT_STARTED");
    }
}
