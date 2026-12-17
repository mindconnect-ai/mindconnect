package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.voice.protocol.VoiceEvent;
import ai.mindconnect.agent.voice.protocol.VoiceEvent.Error.Code;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A turn's way out passes every frame on and counts it by type, an error by its code, and adds up the
 * audio; what the client reports about the speech is counted beside it, and what it reports after the
 * summary was told is told once more, once.
 */
class VoiceTurnTallyTest {

    private final List<String> sent = new ArrayList<>();
    private final VoiceTurnTally tally = new VoiceTurnTally("#2", new VoiceOutput() {
        @Override
        public void send(VoiceEvent event) {
            sent.add(event.type());
        }

        @Override
        public void sendAudio(byte[] audio) {
            sent.add("audio " + audio.length);
        }
    });

    @Test
    void frames_go_out_and_are_counted_by_type_and_errors_by_code() {
        tally.send(new VoiceEvent.Token("Hallo"));
        tally.send(new VoiceEvent.Speech(1, "Hallo.", "audio/mpeg"));
        tally.sendAudio(new byte[300]);
        tally.send(new VoiceEvent.Error(Code.SPEECH_FAILED, "down"));
        tally.send(new VoiceEvent.TurnDone());
        tally.synthesized(400);
        tally.synthesized(900);

        assertThat(sent).containsExactly("token", "speech", "audio 300", "error", "turn_done");
        assertThat(tally.label()).isEqualTo("#2");
        assertThat(tally.sentencesSpoken()).isEqualTo(1);
        assertThat(tally.summary()).isEqualTo("1 sentences spoken, 300 audio bytes; played 0 of 1 (started 0),"
                + " dropped 0, failed 0; synthesis 2 calls 1300 ms (longest 900 ms);"
                + " frames audio 1, error SPEECH_FAILED 1, speech 1, token 1, turn_done 1");
    }

    @Test
    void playback_reports_are_counted_and_the_first_trouble_of_each_kind_is_said_to_be_the_first() {
        tally.send(new VoiceEvent.Speech(1, "Eins.", "audio/mpeg"));
        tally.send(new VoiceEvent.Speech(2, "Zwei.", "audio/mpeg"));

        assertThat(tally.reported("playback_started")).isFalse();
        assertThat(tally.reported("playback_ended")).isFalse();
        assertThat(tally.reported("playback_failed")).isTrue();
        assertThat(tally.reported("playback_failed")).isFalse();
        assertThat(tally.reported("playback_dropped")).isTrue();
        assertThat(tally.reported("microphone_stopped")).isTrue();
        assertThat(tally.reported("page_hidden")).isFalse();

        assertThat(tally.playback()).isEqualTo("played 1 of 2 (started 1), dropped 1, failed 2, microphone stopped 1");
    }

    @Test
    void what_the_client_reports_after_the_summary_is_told_once() {
        tally.send(new VoiceEvent.Speech(1, "Eins.", "audio/mpeg"));
        tally.reported("playback_started");
        tally.summary();

        assertThat(tally.reportedLate()).isNull();

        tally.reported("playback_ended");

        assertThat(tally.reportedLate()).isEqualTo("played 1 of 1 (started 1), dropped 0, failed 0");
        assertThat(tally.reportedLate()).isNull();
    }

    @Test
    void the_first_client_messages_of_each_kind_are_told_one_by_one_the_rest_are_counted_for_the_summary() {
        for (int i = 0; i < VoiceTurnTally.CLIENT_MESSAGES_TOLD; i++) {
            assertThat(tally.logsClientMessage("hush")).isTrue();
        }
        assertThat(tally.logsClientMessage("hush")).isFalse();
        assertThat(tally.logsClientMessage("hush")).isFalse();
        assertThat(tally.logsClientMessage("text")).isTrue();

        assertThat(tally.summary()).endsWith("frames none; not told one by one: hush 2");

        tally.logsClientMessage("hush");

        assertThat(tally.reportedLate()).isEqualTo("played 0 of 0 (started 0), dropped 0, failed 0;"
                + " not told one by one: hush 3");
        assertThat(tally.reportedLate()).isNull();
    }
}
