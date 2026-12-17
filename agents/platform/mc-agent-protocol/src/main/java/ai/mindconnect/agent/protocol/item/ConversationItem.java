package ai.mindconnect.agent.protocol.item;

import java.util.List;
import java.util.Map;

/**
 * The atom of the agent protocol: one entry of a conversation's log and of a
 * response's output. Not called a message: a message is one KIND of item,
 * beside function calls, their outputs, reasoning blocks and interruption requests.
 * The same type serves as turn, storage, stream and API format.
 *
 * <p>Items are immutable values: what happened, said once. Where one item
 * answers another it refers back by id — a {@link FunctionCallOutput}
 * "closes" its {@link FunctionCall}, an {@link InterruptionResponse} answers an
 * {@link InterruptionRequest}.
 *
 * <p>What MEMORY did to an item — compacted, taken out of the window — is
 * deliberately not an item: it is a property of the entry that holds it
 * ({@code MemoryEntry}, and the message row behind it).
 *
 * <p><b>Derived openness:</b> a {@link FunctionCall} or {@link AgentCall}
 * without a matching {@link FunctionCallOutput} (same {@code callId}) is
 * <em>open</em>.
 *
 * <p>May grow in a minor release: a new kind may join this family. A {@code switch} over it outside this
 * SDK should have a {@code default} branch, so code compiled against this version keeps working.
 */
public sealed interface ConversationItem {

    /** A user, assistant or system message, composed of typed content parts. */
    record Message(Role role, List<ContentPart> content) implements ConversationItem {

        public static Message user(String text) {
            return new Message(Role.USER, List.of(new ContentPart.Text(text)));
        }
        public static Message assistant(String text) {
            return new Message(Role.ASSISTANT, List.of(new ContentPart.Text(text)));
        }
        public static Message system(String text) {
            return new Message(Role.SYSTEM, List.of(new ContentPart.Text(text)));
        }
    }

    /**
     * A model reasoning block. {@code signature} is opaque provider replay
     * data (e.g. Anthropic thinking signatures); {@code null} when absent.
     */
    record Reasoning(String text, String signature) implements ConversationItem {}

    /**
     * The model requested a tool invocation. Open until a
     * {@link FunctionCallOutput} with the same {@code callId} exists.
     */
    record FunctionCall(String callId, String name, Map<String, Object> arguments) implements ConversationItem {}

    /**
     * Marker: execution of {@code callId} has actually started. Written
     * immediately before dispatching a tool whose execution is not idempotent,
     * so that a resume after a crash can distinguish "never ran" (safe to run)
     * from "may have run" (must not run again).
     */
    record FunctionCallDispatched(String callId) implements ConversationItem {}

    /** Result of a tool invocation. {@code failed} lets the model react to errors. */
    record FunctionCallOutput(String callId, String output, boolean failed) implements ConversationItem {}

    /**
     * A sub-agent delegation. Spawns a child response; {@code childResponseId}
     * is recorded at spawn time so a resume finds and resumes the existing
     * child instead of spawning a second one. Closed, like a function call,
     * by a {@link FunctionCallOutput} with the same {@code callId} carrying
     * the child's final answer.
     */
    record AgentCall(String callId, String agentName, String input, String childResponseId) implements ConversationItem {}

    /**
     * The run needs something from a human before it can continue: the response
     * ends {@link ai.mindconnect.agent.protocol.ResponseStatus#INCOMPLETE INCOMPLETE} with
     * {@link ai.mindconnect.agent.protocol.IncompleteReason#WAITING_FOR_ANSWER WAITING_FOR_ANSWER} and
     * one such item per open question as its last output, a sub-agent's questions among them.
     *
     * @param requestId what the {@link InterruptionResponse} names: the id of the call that waits
     * @param kind      discriminator for clients, e.g. "tool_approval", "oauth_login", "user_input"
     * @param toolName  the tool of the call that waits
     * @param details   what whoever answers needs to know: the {@code arguments} of the tool for an
     *                  approval, the {@code question} to the user, an authorization URL, …
     */
    record InterruptionRequest(String requestId, String kind, String toolName, Map<String, Object> details)
            implements ConversationItem {

        public static final String TOOL_APPROVAL = "tool_approval";
    }

    /**
     * The human's answer, sent as input of the next response on the conversation: a decision for a
     * request of kind {@code tool_approval}, a reply in words for every other kind — never both.
     *
     * @param approved whether the call may run; {@code null} for a reply in words
     * @param remember with an approval: the tool is not asked about again in the session
     * @param note     with a rejection: what the model reads beside the refusal; may be {@code null}
     * @param text     the reply in words, which is the call's result; {@code null} for a decision
     */
    record InterruptionResponse(String requestId, Boolean approved, boolean remember, String note, String text)
            implements ConversationItem {

        public InterruptionResponse {
            if (requestId == null) {
                throw new IllegalArgumentException("An answer names the question it answers");
            }
            if ((approved == null) == (text == null)) {
                throw new IllegalArgumentException("An answer is either a decision (approved) or a reply in words (text)");
            }
        }

        public static InterruptionResponse decision(String requestId, boolean approved) {
            return new InterruptionResponse(requestId, approved, false, null, null);
        }

        public static InterruptionResponse reply(String requestId, String text) {
            return new InterruptionResponse(requestId, null, false, null, text);
        }
    }
}
