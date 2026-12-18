package ai.mindconnect.agent.loop.domain;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.UnaryOperator;

/**
 * What someone answered to an {@link Interruption}, handed back with the
 * turn when the caller resumes it. Made with the factories and read with
 * {@link #approved()}, {@link #remember()} and {@link #text()}, so nobody
 * reads keys. Underneath the answer is a map — the shape a parked turn
 * stores and a client sends — whose keys stay as they are.
 *
 * <p>An answer has the kind of its question: {@link #approve}, {@link #approveForSession} and
 * {@link #reject} answer a {@link Interruption#TOOL_APPROVAL} and nothing else, {@link #text}
 * answers every other kind and no approval ({@link #decidesApproval()}). An answer of the wrong
 * kind is not delivered, and its question stays open. Which question an answer is for says
 * {@link TurnHistory#questionFor}; {@link #writeOnto} writes it there, for a bare loop and for a
 * session alike.
 *
 * @param interruptionId which interruption this answers: its {@link Interruption#id()}, the id of
 *                       the call that waits — the answer is to what that call asked last
 * @param answer         the answer as data; the factories write it, the readers read it
 */
public record InterruptionAnswer(String interruptionId, Map<String, Object> answer) {

    /** In an answer to a tool approval: whether the call may run. Stored under this key. */
    private static final String APPROVED = "approved";
    /** In an answer to a tool approval: do not ask about this tool again. Stored under this key. */
    private static final String REMEMBER = "remember";
    /** What was said — a rejection's note, the user's reply, a colleague's answer. Stored under this key. */
    private static final String TEXT = "text";
    /** What {@link #of} takes. */
    private static final String SHAPE = "An answer is a decision on an approval (approved; remember with session, "
            + "text as the note with false) or a reply in words (text)";

    public InterruptionAnswer {
        // A key without a value — a refusal without a note, a client's "text": null — is left out.
        Map<String, Object> given = new LinkedHashMap<>();
        answer.forEach((key, value) -> {
            if (value != null) {
                given.put(key, value);
            }
        });
        answer = Map.copyOf(given);
    }

    /** The call may run, this once. Answers a tool approval; no answer to any other question. */
    public static InterruptionAnswer approve(String interruptionId) {
        return new InterruptionAnswer(interruptionId, Map.of(APPROVED, true));
    }

    /**
     * The call may run, and the tool is not to be asked about again in this session — under whatever
     * name it is called. Counts only where a remembered approval does; an {@code ask} rule asks again.
     * Answers a tool approval; no answer to any other question.
     */
    public static InterruptionAnswer approveForSession(String interruptionId) {
        return new InterruptionAnswer(interruptionId, Map.of(APPROVED, true, REMEMBER, Remember.SESSION.wireName()));
    }

    /**
     * The call may not run; {@code note}, which may be {@code null}, is what the model reads instead
     * of a result. Answers a tool approval; no answer to any other question.
     */
    public static InterruptionAnswer reject(String interruptionId, String note) {
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put(APPROVED, false);
        answer.put(TEXT, note);
        return new InterruptionAnswer(interruptionId, answer);
    }

    /**
     * The answer to a tool approval as a client takes it — allowed or not, and whether for the session:
     * {@link #approveForSession} when {@code approved} and remembered for the session, {@link #approve} when
     * only {@code approved}, else {@link #reject} without a note; {@code remember} counts only with
     * {@code approved}.
     */
    public static InterruptionAnswer approval(String interruptionId, boolean approved, Optional<Remember> remember) {
        if (!approved) {
            return reject(interruptionId, "");
        }
        return remember.isPresent() ? approveForSession(interruptionId) : approve(interruptionId);
    }

    /**
     * The answer as a client sends it, checked: a decision — {@code approved}, with {@code remember}
     * ({@code session}, {@link Remember#wireName()}) only when it is {@code true}, with {@code text} as its note only when it is {@code false} — or,
     * without {@code approved}, a reply in words: {@code text}. A key without a value counts as absent.
     *
     * @throws IllegalArgumentException if the answer is neither, has a key of the other, or one besides these
     */
    public static InterruptionAnswer of(String interruptionId, Map<String, Object> given) {
        Map<String, Object> answer = new LinkedHashMap<>();
        given.forEach((key, value) -> {
            if (value != null) {
                answer.put(key, value);
            }
        });
        Object approved = answer.get(APPROVED);
        Object remember = answer.get(REMEMBER);
        Object text = answer.get(TEXT);
        if (!Set.of(APPROVED, REMEMBER, TEXT).containsAll(answer.keySet())
                || (approved != null && !(approved instanceof Boolean))
                || (remember != null && Remember.ofWireName(remember).isEmpty())
                || (text != null && !(text instanceof String))) {
            throw new IllegalArgumentException(SHAPE + " — not " + answer.keySet());
        }
        if (approved == null) {
            if (text == null || remember != null) {
                throw new IllegalArgumentException(SHAPE);
            }
            return text(interruptionId, (String) text);
        }
        if (Boolean.TRUE.equals(approved) ? text != null : remember != null) {
            throw new IllegalArgumentException(SHAPE);
        }
        if (!(Boolean) approved) {
            return reject(interruptionId, (String) text);
        }
        return remember != null ? approveForSession(interruptionId) : approve(interruptionId);
    }

    /** A reply in words — to a question, a hand-off — which becomes the call's result. No answer to a tool approval. */
    public static InterruptionAnswer text(String interruptionId, String text) {
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put(TEXT, text);
        return new InterruptionAnswer(interruptionId, answer);
    }

    /**
     * Whether this decides a tool approval — {@link #approve}, {@link #approveForSession} or
     * {@link #reject} — and so answers no other kind of interruption, as a reply in words answers no
     * approval.
     */
    public boolean decidesApproval() {
        return answer.containsKey(APPROVED);
    }

    /** Whether the call may run: {@code true} for {@link #approve} and {@link #approveForSession}. */
    public boolean approved() {
        return Boolean.TRUE.equals(answer.get(APPROVED));
    }

    /** How long the approval holds beyond its call: {@link Remember#SESSION} for {@link #approveForSession}, else empty. */
    public Optional<Remember> remember() {
        return Remember.ofWireName(answer.get(REMEMBER));
    }

    /**
     * What the model reads instead of a result when a tool approval was not given: that the user
     * declined, the note if there is one, and that it is not to ask for the same call again.
     */
    public String refusal() {
        String declined = "The user did not approve this call" + text().map(note -> ": " + note.strip()).orElse("");
        // A note that ends its own sentence gets no second full stop.
        return declined + (declined.matches("(?s).*[.!?]$") ? "" : ".")
                + " Do not request it again; go on without it, or ask the user what to do instead.";
    }

    /**
     * Writes this answer onto {@code question} ({@link TurnHistory#questionFor}), in the store's one
     * step of changing a message, and only where the question has none yet: the first answer is
     * the one that counts ({@link TurnMessage#withInterruptionAnswer}).
     *
     * @param timedOut whether the answer is a time limit's, given because nobody answered
     * @param update   the store's step: changes the metadata of the message of that id and returns
     *                 the message as it then stands ({@code TurnJournal.updateMessageMetadata})
     * @return the answered question as stored; empty where another answer was written first
     */
    public Optional<TurnMessage> writeOnto(TurnMessage question, boolean timedOut,
                                           BiFunction<String, UnaryOperator<Map<String, Object>>, TurnMessage> update) {
        String answerId = UUID.randomUUID().toString();
        Instant at = Instant.now();
        TurnMessage answered = update.apply(question.id(), metadata -> question.withMetadata(metadata)
                .withInterruptionAnswer(answerId, this, at, timedOut).metadata());
        return Optional.of(answered).filter(kept -> kept.interruptionAnswerId().filter(answerId::equals).isPresent());
    }

    /** What was said — the reply of {@link #text}, the note of {@link #reject}; empty where nothing, or only blanks, was. */
    public Optional<String> text() {
        return Optional.ofNullable(answer.get(TEXT)).map(String::valueOf).filter(said -> !said.isBlank());
    }
}
