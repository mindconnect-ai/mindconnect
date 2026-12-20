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
     * answer goes on with it. {@code messageId} and {@code text} are the user's message, as the REST
     * chat stream's {@code steered} frame carries them.
     */
    record Steered(String messageId, String text) implements VoiceEvent {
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

    /**
     * One spoken sentence; its audio, of {@code mediaType}, follows in the next binary frame. {@code index}
     * counts the turn's sentences from 1.
     */
    record Speech(int index, String text, String mediaType) implements VoiceEvent {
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

    /**
     * Something went wrong: {@code error} is for people, {@code code} for a program — the REST API's codes, and
     * two of the voice's own.
     */
    record Error(String error, Code code) implements VoiceEvent {
        public String type() { return "error"; }

        /** What went wrong, for a program. */
        public enum Code {
            /**
             * The command cannot be used: no JSON the server reads, a request that cannot be, one that needs an
             * open conversation before {@code start}, a second {@code start}.
             */
            INVALID,
            /** A text frame longer than a command may be, dropped; a recording longer than one utterance may be. */
            TOO_LARGE,
            /** The session does not exist, or the caller may not see it. */
            NOT_FOUND,
            /** The caller may see what they named, but not do this with it. */
            FORBIDDEN,
            /** The turn could not be run, or failed; or what was said could not be transcribed. */
            FAILED,
            /** No audio arrived, or nothing was heard in it. */
            NOTHING_HEARD,
            /** One sentence could not be spoken; the turn goes on, the answer arrives as text. */
            SPEECH_FAILED
        }
    }
}
