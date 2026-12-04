package ai.mindconnect.agent.protocol.item;

import java.util.List;
import java.util.Map;

/**
 * The atom of the agent protocol: one entry of a conversation's log and of a
 * response's output. Not called a message: a message is one KIND of item,
 * beside function calls, their outputs, reasoning blocks and approval requests.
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
     * The run needs something from a human before it can continue: the turn
     * ends with status {@code INCOMPLETE(WAITING_FOR_APPROVAL)} and this item
     * as the last output. In nested delegation the request bubbles up: every
     * level appends it, {@code originResponseId} points at the response that
     * raised it.
     *
     * @param kind    discriminator for clients, e.g. "tool_approval",
     *                "oauth_login", "user_input"
     * @param payload kind-specific data (tool name and arguments, an
     *                authorization URL, a question to the user, …)
     */
    record InterruptionRequest(String requestId, String kind, Map<String, Object> payload,
                               String originResponseId) implements ConversationItem {

        public static final String TOOL_APPROVAL = "tool_approval";

        /**
         * The approval a single {@link FunctionCall} needs. {@code requestId}
         * is the turn's id — it says WHICH request is waiting, not which call,
         * so the call is named in the payload and an
         * {@link InterruptionResponse} is paired to the oldest request of that id
         * that has no answer yet.
         */
        public static InterruptionRequest toolApproval(String requestId, FunctionCall call) {
            return new InterruptionRequest(requestId, TOOL_APPROVAL,
                    Map.of("callId", call.callId(),
                           "name", call.name(),
                           "arguments", call.arguments() == null ? Map.of() : call.arguments()),
                    null);
        }

        /** The call this request is about, or {@code null} for other kinds. */
        public String callId() {
            Object callId = payload == null ? null : payload.get("callId");
            return callId == null ? null : String.valueOf(callId);
        }
    }

    /**
     * The human's answer, sent as input of the next response on the conversation.
     *
     * @param approved whether the call may run, for a request of kind {@code tool_approval}; not
     *                 read for any other kind
     * @param note     what was said: beside a rejection what the model reads with the refusal, for
     *                 a request of any other kind the reply in words, which is the call's result
     */
    record InterruptionResponse(String requestId, boolean approved, String note) implements ConversationItem {}
}
