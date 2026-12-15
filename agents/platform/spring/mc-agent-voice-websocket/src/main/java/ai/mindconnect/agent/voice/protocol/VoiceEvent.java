package ai.mindconnect.agent.voice.protocol;

import ai.mindconnect.agent.loop.domain.Interruption;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * What the server sends as a JSON text frame. What a turn says carries the type and fields of the
 * REST chat stream's frame for the same thing ({@code token}, {@code done}, {@code incomplete});
 * what only a voice conversation has is named in the same style. A {@link Speech} event is
 * followed by exactly one binary frame with its audio.
 */
public sealed interface VoiceEvent {

    @JsonProperty("type")
    String type();

    /** The conversation is open; {@code speech} says whether answers come as audio too. */
    record Ready(String sessionId, boolean speech) implements VoiceEvent {
        public String type() { return "ready"; }
    }

    /** What was heard in the last utterance. */
    record Transcript(String text) implements VoiceEvent {
        public String type() { return "transcript"; }
    }

    /**
     * What was just said went into the running turn, as the typed chat steers one: no new turn, the
     * answer goes on and takes it up.
     */
    record Steered() implements VoiceEvent {
        public String type() { return "steered"; }
    }

    /** The turn stands in line behind another turn of the session, which has not ended yet. */
    record Queued(String turnId) implements VoiceEvent {
        public String type() { return "queued"; }
    }

    /** A fragment of the agent's answer as it forms. */
    record Token(String text) implements VoiceEvent {
        public String type() { return "token"; }
    }

    /** One spoken sentence; its audio follows in the next binary frame. */
    record Speech(int sequence, String text, String contentType) implements VoiceEvent {
        public String type() { return "speech"; }
    }

    /**
     * The agent's turn came to its end, as the REST chat stream's {@code done} frame says it: {@code text}
     * is the whole answer — the authority over the tokens —, {@code status} how it ended, {@code incompleteReason}
     * why an incomplete one stopped, {@code roundCap} the round cap a completed one answered at.
     */
    record Done(String text, String status, String incompleteReason, Integer roundCap) implements VoiceEvent {
        public String type() { return "done"; }
    }

    /**
     * The turn waits for answers to {@code interruptions} — a tool approval, a question to the user —
     * as the REST chat stream's {@code incomplete} frame says it. With {@code answerByVoice} the agent
     * asks the first of them aloud and takes the next utterance as the answer, so the client listens on;
     * without it they are answered in the chat.
     */
    record Incomplete(String turnId, List<Interruption> interruptions, boolean answerByVoice)
            implements VoiceEvent {
        public String type() { return "incomplete"; }
    }

    /** What was just said answered the question the turn waited for; the turn goes on and is spoken. */
    record Answered() implements VoiceEvent {
        public String type() { return "answered"; }
    }

    /** The turn is over; the client may listen again. */
    record TurnDone() implements VoiceEvent {
        public String type() { return "turn_done"; }
    }

    /** Something went wrong; {@code code} is stable, {@code message} is for people. */
    record Error(Code code, String message) implements VoiceEvent {
        public String type() { return "error"; }

        /** What went wrong, for a program. */
        public enum Code {
            /** The command was no JSON the server reads. */
            BAD_MESSAGE,
            /** The command was read, but asks for something that cannot be. */
            BAD_REQUEST,
            /** A text frame longer than a command may be; it was dropped. */
            MESSAGE_TOO_LONG,
            /** The session does not exist, or the caller may not see it. */
            NOT_FOUND,
            /** The caller may see what they named, but not do this with it. */
            FORBIDDEN,
            /** A command that needs an open conversation came before {@code start}. */
            NOT_STARTED,
            /** A second {@code start} on the same connection. */
            ALREADY_STARTED,
            /** No audio arrived, or nothing was heard in it. */
            NOTHING_HEARD,
            /** The recording is longer than one utterance may be; the rest of it is dropped. */
            UTTERANCE_TOO_LONG,
            /** The turn could not be run, or failed. */
            TURN_FAILED,
            /** One sentence could not be spoken; the turn goes on, the answer arrives as text. */
            SPEECH_FAILED
        }
    }
}
