package ai.mindconnect.agent.voice.protocol;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * What a client sends as a JSON text frame. Audio itself travels in binary
 * frames between {@link Start} (or the previous turn) and {@link AudioEnd}. Names follow
 * the REST API: {@code agentId} as {@code POST /api/sessions} takes it.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = VoiceCommand.Start.class, name = "start"),
        @JsonSubTypes.Type(value = VoiceCommand.AudioEnd.class, name = "audio_end"),
        @JsonSubTypes.Type(value = VoiceCommand.Text.class, name = "text"),
        @JsonSubTypes.Type(value = VoiceCommand.Hush.class, name = "hush"),
        @JsonSubTypes.Type(value = VoiceCommand.Resume.class, name = "resume"),
        @JsonSubTypes.Type(value = VoiceCommand.Cancel.class, name = "cancel"),
        @JsonSubTypes.Type(value = VoiceCommand.Bye.class, name = "bye"),
        @JsonSubTypes.Type(value = VoiceCommand.ClientEvent.class, name = "client_event")
})
public sealed interface VoiceCommand {

    /**
     * Opens the conversation, once per connection.
     *
     * @param agentId     the agent's id — required unless {@code sessionId} resumes one
     * @param sessionId   a session of the caller's to continue, or {@code null} for a new one
     * @param language    ISO-639-1 code of the spoken language, or {@code null} for the server's default
     * @param inputFormat the container of the audio the client sends, e.g. {@code webm}, {@code wav}
     * @param voice       the voice to answer in, or {@code null} for the speech config's
     * @param message     an optional first message, run as a turn right away (e.g. the brief
     *                    that makes the agent open the conversation)
     */
    record Start(String agentId, String sessionId, String language, String inputFormat, String voice,
                 String message) implements VoiceCommand {
    }

    /** The binary frames since the last turn are one utterance: transcribe it and answer. */
    record AudioEnd() implements VoiceCommand {
    }

    /** A typed message instead of speech. */
    record Text(String text) implements VoiceCommand {
    }

    /**
     * Stop speaking what the answer has so far — the caller talks over it — while the turn goes on. What
     * the caller says next goes into that turn; what the agent writes after taking it up is spoken.
     */
    record Hush() implements VoiceCommand {
    }

    /**
     * Speak again after a {@link Hush} that came to nothing — the caller's sound was noise, and no
     * utterance follows. What the hush dropped stays dropped; what the agent writes from now on is spoken.
     */
    record Resume() implements VoiceCommand {
    }

    /** Stop the conversation's turn and its speech. */
    record Cancel() implements VoiceCommand {
    }

    /** End the conversation; the server closes the connection. {@code reason} says what ended it, for the log. */
    record Bye(String reason) implements VoiceCommand {
    }

    /**
     * What happened on the client that the server cannot see, for the log; it changes nothing.
     *
     * @param event    {@code playback_started}, {@code playback_ended}, {@code playback_dropped},
     *                 {@code playback_failed}, {@code microphone_stopped}, {@code microphone_resumed},
     *                 {@code page_hidden}, {@code page_visible} or {@code utterance_dropped}; required
     * @param index    the {@code index} of the {@code speech} event whose audio it is about, or {@code null}
     * @param reason   why, for a drop, a failure or a stopped microphone (e.g. {@code NotAllowedError}), or
     *                 {@code null}
     */
    record ClientEvent(String event, Integer index, String reason) implements VoiceCommand {
        public ClientEvent {
            if (event == null || event.isBlank()) throw new IllegalArgumentException("A client_event names its event");
        }
    }
}
