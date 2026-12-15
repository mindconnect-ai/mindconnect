package ai.mindconnect.demo.voice;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import ai.mindconnect.demo.voice.VoiceDemo.Events;
import ai.mindconnect.demo.voice.VoiceDemo.Spoken;

class EventsTest {

    private final ByteArrayOutputStream printed = new ByteArrayOutputStream();
    private final List<Spoken> spoken = new ArrayList<>();
    private final Events events = new Events(new PrintStream(printed, true, StandardCharsets.UTF_8), spoken::add);

    @Test
    void each_binary_frame_is_the_audio_of_the_speech_event_before_it() {
        events.event("{\"type\":\"speech\",\"sequence\":1,\"text\":\"Hallo.\",\"contentType\":\"audio/wav\"}");
        events.audio(new byte[] {1});
        events.event("{\"type\":\"token\",\"text\":\"Wie \"}");
        events.event("{\"type\":\"speech\",\"sequence\":2,\"text\":\"Wie geht's?\",\"contentType\":\"audio/wav\"}");
        events.audio(new byte[] {2});

        assertThat(spoken).extracting(Spoken::seq).containsExactly(1, 2);
        assertThat(spoken).extracting(Spoken::text).containsExactly("Hallo.", "Wie geht's?");
        assertThat(spoken.get(1).audio()).containsExactly(2);
    }

    @Test
    void audio_nobody_announced_is_dropped() {
        events.audio(new byte[] {1});
        events.event("{\"type\":\"speech\",\"sequence\":1,\"text\":\"Hallo.\",\"contentType\":\"audio/wav\"}");
        events.audio(new byte[] {2});
        events.audio(new byte[] {3});

        assertThat(spoken).hasSize(1);
        assertThat(spoken.get(0).audio()).containsExactly(2);
    }

    @Test
    void after_a_cancel_the_rest_of_the_old_turn_is_not_played() {
        events.ignoreSpeech(true);
        events.event("{\"type\":\"speech\",\"sequence\":3,\"text\":\"Noch was.\",\"contentType\":\"audio/wav\"}");
        events.audio(new byte[] {3});
        events.ignoreSpeech(false);
        events.event("{\"type\":\"speech\",\"sequence\":1,\"text\":\"Neu.\",\"contentType\":\"audio/wav\"}");
        events.audio(new byte[] {1});

        assertThat(spoken).extracting(Spoken::text).containsExactly("Neu.");
    }

    @Test
    void the_transcript_and_the_answer_are_printed_as_they_come() {
        events.event("{\"type\":\"ready\",\"sessionId\":\"s1\",\"speech\":true}");
        events.event("{\"type\":\"transcript\",\"text\":\"Wie spät ist es?\"}");
        events.event("{\"type\":\"token\",\"text\":\"Es ist \"}");
        events.event("{\"type\":\"token\",\"text\":\"neun.\"}");
        events.event("{\"type\":\"done\",\"text\":\"Es ist neun.\",\"status\":\"completed\"}");
        events.event("{\"type\":\"error\",\"code\":\"NOTHING_HEARD\",\"message\":\"Nothing was heard\"}");
        events.event("{\"type\":\"something_new\"}");

        assertThat(printed.toString(StandardCharsets.UTF_8))
                .contains("Connected, session s1\n")
                .contains("you: Wie spät ist es?\nagent: Es ist neun.\n")
                .contains("error NOTHING_HEARD: Nothing was heard");
    }
}
