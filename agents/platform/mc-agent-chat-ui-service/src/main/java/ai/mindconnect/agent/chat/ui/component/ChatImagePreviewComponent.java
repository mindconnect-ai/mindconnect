package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ui.route.ChatFileRoutes;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.plugin.attachment.AttachmentPlugin;
import ai.mindconnect.ui.ext.markdown.UiMarkdown;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiStack;

import java.util.List;
import java.util.Set;

/**
 * Chat UI: the images that go with the next message, as thumbnails in the composer. Each carries a Remove that
 * detaches it again, so an image pasted by mistake never reaches the model.
 */
public final class ChatImagePreviewComponent {

    private ChatImagePreviewComponent() {}

    public static final String CSS_CLASS = "chat-image-previews";

    public static final String ITEM_CSS_CLASS = "chat-image-preview";

    public static String id(SessionId sessionId) {
        return "chat-image-previews-" + sessionId.value();
    }

    /** The attached images no message has announced yet: those the next message takes along. */
    public static List<SessionAttachment> pending(List<SessionAttachment> attachments, List<ManagedMessage> history) {
        if (attachments == null) return List.of();
        Set<String> told = AttachmentPlugin.told(history.stream().map(ManagedMessage::message).toList());
        return attachments.stream()
                .filter(file -> file.isImage() && file.id().isPresent() && !told.contains(file.name()))
                .toList();
    }

    public static UiStack strip(SessionId sessionId, List<SessionAttachment> images) {
        UiStack strip = UiStack.of(id(sessionId)).direction(UiStack.Direction.HORIZONTAL).gap(8);
        images.forEach(image -> strip.child(thumbnail(sessionId, image)));
        return strip.withCssClass(CSS_CLASS);
    }

    private static UiStack thumbnail(SessionId sessionId, SessionAttachment image) {
        String fileId = image.id().orElseThrow();
        String picture = "![" + MarkdownText.safe(MessageComponent.markdownSafe(image.name())) + "]("
                + ChatFileRoutes.CONTENT.url(sessionId.value(), fileId) + ")";
        return UiStack.of("chat-image-preview-" + fileId)
                .child(UiMarkdown.of("chat-image-preview-picture-" + fileId, picture))
                .child(UiAction.icon("chat-image-preview-remove-" + fileId, "Remove " + image.name()).icon("x")
                        .onClick(ChatFileRoutes.detach(sessionId.value(), image.name())))
                .withCssClass(ITEM_CSS_CLASS);
    }
}
