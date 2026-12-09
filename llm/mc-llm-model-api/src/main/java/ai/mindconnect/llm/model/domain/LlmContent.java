package ai.mindconnect.llm.model.domain;

/**
 * One block of an {@link LlmMessage}'s content, as a chat model renders it into
 * the provider's content array. Media travels inline as base64 — the chat model
 * is the last stop before the wire, so this is where bytes belong; the
 * conversation records upstream carry references only.
 *
 * <p>Text-only messages are one {@link Text}, which the chat models send as the
 * plain string every endpoint understands.
 */
public sealed interface LlmContent {

    /** A run of text. */
    record Text(String text) implements LlmContent {
        public Text {
            if (text == null) text = "";
        }
    }

    /** An image, base64-encoded, with its media type ({@code image/png}, …). */
    record Image(String base64, String mediaType) implements LlmContent {}

    /** A document, base64-encoded, with its media type and the name the provider shows. */
    record Document(String base64, String mediaType, String name) implements LlmContent {}
}
