package ai.mindconnect.agent.loop.adapter.llm;

import java.util.Base64;

import ai.mindconnect.agent.SessionId;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ContentPart.MediaSource;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import java.util.List;

import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.MediaReader;
import ai.mindconnect.llm.management.domain.LlmCapability;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.model.domain.LlmContent;

/**
 * The parts of a user's message as one model reads them in one request.
 * Inline media goes as it is. A stored file is read and sent when the model
 * reads that kind and the message belongs to the turn underway; otherwise a
 * note stands in for it. A request repeats the whole history, and an image
 * repeated in every request costs its tokens every time — once the turn
 * that brought it is over, the note names it and the model can ask for it
 * again.
 */
final class MediaParts {

    /** Largest file sent inline; above it the note says so. */
    static final long MAX_INLINE_BYTES = 20L * 1024 * 1024;

    /** The tool that shows an earlier attachment again — named in the note when the agent has it. */
    private static final String VIEWER_TOOL = "view_attachment";

    private final MediaReader media;
    private final SessionId sessionId;
    private final LlmConfig model;
    private final TurnId turnId;
    private final boolean viewerOffered;

    /**
     * @param sessionId the session the call is for; {@code null} outside a session
     * @param model     the configuration of the model asked; {@code null} where nothing is known of it
     * @param turnId    the request id of the call, which in a session is the turn's id
     */
    MediaParts(MediaReader media, SessionId sessionId, LlmConfig model, TurnId turnId, List<ToolDefinition> tools) {
        this.media = media;
        this.sessionId = sessionId;
        this.model = model;
        this.turnId = turnId;
        this.viewerOffered = tools.stream().anyMatch(offered -> VIEWER_TOOL.equals(offered.name()));
    }

    LlmContent llmContent(ContentPart part, TurnMessage message) {
        return switch (part) {
            case ContentPart.Text text -> new LlmContent.Text(text.text());
            case ContentPart.Image image when image.source() instanceof MediaSource.Inline inline ->
                    new LlmContent.Image(inline.base64Data(), inline.mediaType());
            case ContentPart.Document document when document.source() instanceof MediaSource.Inline inline ->
                    new LlmContent.Document(inline.base64Data(), inline.mediaType(), document.name());
            case ContentPart.Image image when image.source() instanceof MediaSource.FileId file ->
                    stored(file, "image", image.name(), LlmCapability.VISION, message);
            case ContentPart.Document document when document.source() instanceof MediaSource.FileId file ->
                    stored(file, "document", document.name(), LlmCapability.DOCUMENTS, message);
            default -> throw new IllegalArgumentException(
                    "This gateway sends text, images and documents, inline or from the file store; it cannot send "
                            + part.getClass().getSimpleName() + sourceOf(part));
        };
    }

    private LlmContent stored(MediaSource.FileId file, String kind, String name, LlmCapability needed,
                              TurnMessage message) {
        String what = kind + " attached" + (name == null ? "" : ": " + name);
        if (model == null || !model.supports(needed)) {
            return note(what, "this model does not read " + kind + "s, so it is not included");
        }
        if (!turnId.equals(message.turnId())) {
            return note(what, viewerOffered
                    ? "sent in an earlier turn, not resent; call " + VIEWER_TOOL + "(\"" + name + "\") to see it again"
                    : "sent in an earlier turn, not resent");
        }
        MediaSource.Inline content = media.read(sessionId, file).orElse(null);
        if (content == null) {
            return note(what, "no longer available");
        }
        if (Base64.getDecoder().decode(content.base64Data()).length > MAX_INLINE_BYTES) {
            return note(what, "too large to send inline");
        }
        return needed == LlmCapability.VISION
                ? new LlmContent.Image(content.base64Data(), content.mediaType())
                : new LlmContent.Document(content.base64Data(), content.mediaType(), name);
    }

    /** What stands in for media the model does not get, marked so it is not taken for something the user typed. */
    private static LlmContent.Text note(String what, String reason) {
        return new LlmContent.Text("[System note — " + what + " — " + reason + ".]");
    }

    /** Where a part that cannot be sent comes from, for the message that says so. */
    private static String sourceOf(ContentPart part) {
        MediaSource source = switch (part) {
            case ContentPart.Image image -> image.source();
            case ContentPart.Document document -> document.source();
            case ContentPart.Audio audio -> audio.source();
            case ContentPart.Text ignored -> null;
        };
        return source == null ? "" : " from " + source.getClass().getSimpleName();
    }
}
