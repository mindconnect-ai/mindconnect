package ai.mindconnect.agent.session.domain;

/** Whether a turn may start, and with what. */
public sealed interface TurnAdmission {

    /** @param request the input as it goes into the turn — a guard may have rewritten it */
    record Admitted(TurnRequest request) implements TurnAdmission { }

    /** @param reason what the caller is told */
    record Refused(String reason) implements TurnAdmission { }

    /** The turn starts with this request. */
    static TurnAdmission admit(TurnRequest request) {
        return new Admitted(request);
    }

    /** The turn does not start; the caller is told {@code reason}. */
    static TurnAdmission refuse(String reason) {
        return new Refused(reason);
    }
}
