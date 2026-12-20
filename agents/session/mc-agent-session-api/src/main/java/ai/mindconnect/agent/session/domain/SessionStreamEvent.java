package ai.mindconnect.agent.session.domain;

import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.StreamEvent;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnOutcome.IncompleteReason;

/**
 * What the runtime tells of a turn as a whole — what the loop that runs it
 * cannot know: that the turn stands still, how it ended, that it is the turn
 * of an agent another turn called. Together with the loop's
 * {@link ai.mindconnect.agent.loop.domain.TurnStreamEvent} this is what a
 * client of a session draws; the names are those a client of the REST API
 * reads.
 *
 * <p>A closed family, so a {@code switch} over it needs no {@code default}. A
 * kind the runtime does not know — a plugin's — is an {@link Other}, read in
 * its typed form with {@link TurnEvent#as} and the plugin's
 * {@link EventType}.
 *
 * <p>May grow in a minor release: a new kind may join this family. A {@code switch} over it outside this
 * SDK should have a {@code default} branch, so code compiled against this version keeps working.
 */
public sealed interface SessionStreamEvent extends StreamEvent {

    /**
     * The turn stands still for an answer: told once nothing of it works any more and a call of
     * it, or of a sub-agent it waits for, asks — not when the first call asks while others still
     * run; each question is told as its own event the moment it is asked. A turn stands still
     * anew after an answer let it work again, so it may tell this more than once before it ends;
     * what it asks then is what {@code TurnService.findTurn} lists.
     */
    record Waiting() implements SessionStreamEvent {
        @Override public String kind() {
            return "waiting";
        }

        @Override public Map<String, Object> toDetails() {
            return Map.of();
        }
    }

    /**
     * Something the turn waited for has been answered: told once for each answer that is
     * delivered, before the call that was answered does anything with it. Other questions of the
     * turn may still be open, and what the answer set in motion — a tool that runs now — may take
     * its time before the model is asked again.
     */
    record Resumed() implements SessionStreamEvent {
        @Override public String kind() {
            return "resumed";
        }

        @Override public Map<String, Object> toDetails() {
            return Map.of();
        }
    }

    /**
     * An approval a turn asked for no longer waits: told once, when the answer reaches the turn,
     * so whoever shows the request can take it away.
     *
     * <p>The id goes out as {@code callId}.
     *
     * @param interruptionId  the interruption that was answered, as in its
     *                        {@link ai.mindconnect.agent.loop.domain.TurnInterruptionEvent.ApprovalRequested}
     * @param originSessionId the session the call was made in
     * @param turnId          the turn whose call waited
     */
    record ApprovalResolved(String interruptionId, SessionId originSessionId, TurnId turnId,
                            Resolution resolution) implements SessionStreamEvent {

        /** How the request was settled. */
        public enum Resolution {
            APPROVED,
            REJECTED,
            /** Nobody answered within the approval time limit: the call was rejected as by a user. */
            TIMED_OUT
        }

        @Override public String kind() {
            return "approval_resolved";
        }

        @Override public Map<String, Object> toDetails() {
            return StreamEvent.detailsOf("callId", interruptionId,
                    "originSessionId", originSessionId, "turnId", turnId, "resolution", resolution.name());
        }
    }

    /**
     * The turn came to its end: completed or incomplete. A cancelled turn ends as {@link Cancelled},
     * also where it stopped itself and has an outcome, so a cancelled turn has one end to read.
     *
     * @param text             the answer; empty for a turn that ended without one
     * @param incompleteReason why a turn that ended {@link TurnStatus#INCOMPLETE} did; empty otherwise.
     *                         Sent and kept under {@code incompleteReason} as the enum's name, absent when empty
     * @param roundCap         the round cap a completed turn reached, answering in a last call that could
     *                         call no tool; empty when it answered before. Sent and kept under {@code roundCap},
     *                         absent when empty
     */
    record Done(TurnStatus status, String text, Optional<IncompleteReason> incompleteReason,
                Optional<Integer> roundCap) implements SessionStreamEvent {
        @Override public String kind() {
            return "done";
        }

        @Override public Map<String, Object> toDetails() {
            Map<String, Object> details = StreamEvent.detailsOf("status", status.name(), "text", text,
                    "incompleteReason", incompleteReason.map(Enum::name).orElse(null));
            roundCap.ifPresent(cap -> details.put("roundCap", cap));
            return details;
        }
    }

    /**
     * The turn broke off before it came to an outcome: it {@linkplain Failed failed} (kind
     * {@code error}), or it was {@linkplain Cancelled cancelled} (kind {@code cancelled}).
     */
    sealed interface BrokenOff extends SessionStreamEvent {

        /** What happened, for a person. */
        String message();
    }

    /**
     * The turn failed ({@link TurnStatus#FAILED}); its failure says what went wrong in a form a
     * listener can act on, as {@code Turn.failure()} does. Kept with the status {@code FAILED},
     * the {@code message} and, for any kind but {@link TurnFailure.Kind#OTHER}, the kind under
     * {@code failureKind}; an event kept without one reads back as {@code OTHER}.
     */
    record Failed(TurnFailure failure) implements BrokenOff {
        @Override public String kind() {
            return "error";
        }

        @Override public String message() {
            return failure.message();
        }

        @Override public Map<String, Object> toDetails() {
            Map<String, Object> details = StreamEvent.detailsOf("status", TurnStatus.FAILED.name(),
                    "message", failure.message());
            if (failure.kind() != TurnFailure.Kind.OTHER) {
                details.put("failureKind", failure.kind().name());
            }
            return details;
        }
    }

    /**
     * The turn was cancelled ({@link TurnStatus#CANCELLED}), whether it was stopped from outside or
     * saw the stop and ended itself: no failure, what whoever cancelled it asked for. Kept with the
     * status {@code CANCELLED} and the {@code message}.
     */
    record Cancelled(String message) implements BrokenOff {
        @Override public String kind() {
            return "cancelled";
        }

        @Override public Map<String, Object> toDetails() {
            return StreamEvent.detailsOf("status", TurnStatus.CANCELLED.name(), "message", message);
        }
    }

    /**
     * A steering message was taken into the turn, right after it was written into the session:
     * where a client shows it, in the place the model reads it.
     *
     * @param messageId the id of the user message it became, which is the id it waited under
     */
    record Steered(String messageId, String text) implements SessionStreamEvent {

        /** The metadata key that marks a user message as a steering message taken into a running turn. */
        public static final String STEERING = "steering";

        @Override public String kind() {
            return "steered";
        }

        @Override public Map<String, Object> toDetails() {
            return StreamEvent.detailsOf("messageId", messageId, "text", text);
        }
    }

    /**
     * A turn another turn started has begun: an agent that was called.
     *
     * @param origin where the agent came from, as the list of sub-agents says it ({@code this project},
     *               {@code the user's home}); empty for an agent of the runtime's own
     */
    record SubAgentStarted(String agentName, Optional<String> origin) implements SessionStreamEvent {
        @Override public String kind() {
            return "sub_agent_started";
        }

        @Override public Map<String, Object> toDetails() {
            return StreamEvent.detailsOf("agentName", agentName, "origin", origin.orElse(null));
        }
    }

    /**
     * A turn another turn started is over, however it ended: a client closes the sub-agent it shows with it.
     *
     * @param status how it ended, as {@link Done#status()} says it of a turn — {@code FAILED} for one that broke off
     * @param text   the sub-agent's answer, as {@link Done#text()} is a turn's; sent under {@code text}
     * @param error  why a failed one broke off, as {@link Failed#message()} says it; {@code null} otherwise
     */
    record SubAgentDone(String agentName, TurnStatus status, String text, String error) implements SessionStreamEvent {
        @Override public String kind() {
            return "sub_agent_done";
        }

        @Override public Map<String, Object> toDetails() {
            return StreamEvent.detailsOf("agentName", agentName, "status", status.name(), "text", text,
                    "error", error);
        }
    }

    /** An event of a kind the runtime does not know. */
    record Other(TurnEvent event) implements SessionStreamEvent {
        @Override public String kind() {
            return event.kind();
        }

        @Override public Map<String, Object> toDetails() {
            return event.details();
        }
    }
}
