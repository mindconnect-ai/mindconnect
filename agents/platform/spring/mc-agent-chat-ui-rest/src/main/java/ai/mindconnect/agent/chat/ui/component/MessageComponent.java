package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.plugin.attachment.AttachmentPlugin;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.ui.ext.markdown.UiMarkdown;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.agent.chat.ui.rest.ChatUiController;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;
import ai.mindconnect.ui.model.UiList;

import java.time.format.DateTimeFormatter;
import java.util.List;
import ai.mindconnect.agent.SessionId;

/**
 * One message in the conversation: who said it, when, what it cost in tokens,
 * and — for the user's own messages — the two actions that rewrite history
 * from that point (regenerate, delete-from-here).
 *
 * <p>Its own component so a list is not the only thing that can show a
 * message: a trace view, a sub-agent card or a search result can render the
 * same bubble without inheriting the list's machinery.
 */
public final class MessageComponent {

    /** On a message inserted for the user: the tool that did. */
    private static final String INSERTED_BY = "insertedBy";
    /** On such a message: the name of the file it shows again. */
    private static final String ATTACHMENT = "attachment";

    private final SessionId sessionId;
    private final ManagedAgent agent;
    private final ManagedMessage message;
    private final boolean fromUser;
    private final DateTimeFormatter timeFormat;

    public MessageComponent(SessionId sessionId, ManagedAgent agent, ManagedMessage message,
                            boolean fromUser, DateTimeFormatter timeFormat) {
        this.sessionId = sessionId;
        this.agent = agent;
        this.message = message;
        this.fromUser = fromUser;
        this.timeFormat = timeFormat;
    }

    public UiList.Item item() {
        return chatItem(message, fromUser);
    }

    String withAttachmentChip(ManagedMessage m) {
        return userBubble(sessionId, m.message());
    }

    /**
     * Built from the message itself, so the bubble shown the moment a turn is
     * sent matches the one the stored message renders later. The attachment
     * line and the round-cap note of an answer are rendering only; the stored
     * text is what was said.
     */
    public static String userBubble(SessionId sessionId, ai.mindconnect.agent.loop.domain.TurnMessage message) {
        List<String> attached = names(message, AttachmentPlugin.ANNOUNCED);
        List<String> removed = names(message, AttachmentPlugin.DETACHED);
        StringBuilder out = new StringBuilder();
        if (!attached.isEmpty()) out.append(icon("paperclip")).append(" *").append(MarkdownText.safe(String.join(", ", attached))).append("*\n\n");
        if (!removed.isEmpty()) out.append(icon("trash-2")).append(" *").append(MarkdownText.safe(String.join(", ", removed))).append(" removed*\n\n");
        out.append(MarkdownText.safe(message.text()));
        for (var part : message.content()) {
            if (part instanceof ai.mindconnect.agent.loop.domain.ContentPart.Image image
                    && image.source() instanceof ai.mindconnect.agent.loop.domain.ContentPart.MediaSource.FileId file) {
                image(out, sessionId, file.fileId(), image.name());
            } else if (part instanceof ai.mindconnect.agent.loop.domain.ContentPart.Document document) {
                document(out, document.name());
            }
        }
        message.roundCap().ifPresent(cap -> out.append("\n\n").append(icon("info"))
                .append(" *Answered at the round cap of ").append(cap).append(" tool rounds; it may leave things open.*"));
        if (Boolean.TRUE.equals(message.metadata().get(SessionStreamEvent.Steered.STEERING))) {
            out.append("\n\n").append(icon("corner-down-right")).append(" *sent during the turn*");
        }
        return out.toString();
    }

    private static List<String> names(ai.mindconnect.agent.loop.domain.TurnMessage message, String key) {
        return message.metadata().get(key) instanceof java.util.Collection<?> names
                ? names.stream().map(String::valueOf).toList() : List.of();
    }

    /** The thumbnail opens the original in a new tab: the renderer gives every link {@code target="_blank"}. */
    private static void image(StringBuilder out, SessionId sessionId, String fileId, String name) {
        String url = contentUrl(sessionId, fileId);
        out.append("\n\n[![").append(MarkdownText.safe(markdownSafe(name))).append("](")
                .append(url).append(")](").append(url).append(")");
    }

    private static void document(StringBuilder out, String name) {
        out.append("\n\n").append(icon("file-text")).append(" *").append(MarkdownText.safe(markdownSafe(name))).append("*");
    }

    /** Where the chat serves a file it holds, inline — see {@code ChatFilesUiController#content}. */
    private static String contentUrl(SessionId sessionId, String fileId) {
        return "/chat/api/sessions/" + sessionId.value() + "/chat-files/"
                + java.net.URLEncoder.encode(fileId, java.nio.charset.StandardCharsets.UTF_8) + "/content";
    }

    /** Raw HTML passes through markdown; safe because the name is a sprite id, never user input. */
    private static String icon(String name) {
        return "<svg class=\"sui-icon\" aria-hidden=\"true\"><use href=\"/sui/icons.svg#" + name + "\"></use></svg>";
    }

    /** A file name inside markdown link syntax: brackets and parentheses would end it early. */
    private static String markdownSafe(String name) {
        return name == null ? "" : name.replaceAll("[\\[\\]()*_`]", "");
    }

    private UiList.Item chatItem(ManagedMessage m, boolean isUser) {
        if (AttachmentPlugin.VIEW_TOOL.equals(m.message().metadata().get(INSERTED_BY))) {
            return reshownItem(m);
        }
        var fromSubAgent = isUser ? SubAgentMessage.of(m.message().text()) : java.util.Optional.<SubAgentMessage>empty();
        if (fromSubAgent.isPresent()) {
            return subAgentItem(m, fromSubAgent.get());
        }
        String speaker = isUser ? "You" : agent.definition().name();
        String time    = timeFormat.format(m.sentAt());
        String label   = speaker + "  [" + time + "]" + messageTokenSuffix(m);
        String css     = isUser ? "user-message" : "bot-message";
        long seq       = m.sequence();

        var item = UiList.Item.of(m.id(), label)
                .content(UiMarkdown.of("msg-" + m.id(), withAttachmentChip(m)).withCssClass(css));

        if (isUser) {
            item.action(UiAction.icon("regen-" + m.id(), "Regenerate").icon("refresh-cw")
                    .confirm("Delete the response(s) after this message and generate a new one?")
                    // Plain dispatch: the regenerated turn streams on the session's stream.
                    .onClick(trigger(on(ChatUiController.class).regenerate(sessionId.value(), seq, null))));
        }

        return item.action(deleteFromHere(m));
    }

    /** Not the user's: no regenerating from it, and its sender on the speaker line. */
    private UiList.Item subAgentItem(ManagedMessage m, SubAgentMessage said) {
        String label = said.speaker() + "  [" + timeFormat.format(m.sentAt()) + "]";
        return UiList.Item.of(m.id(), label)
                .content(UiMarkdown.of("msg-" + m.id(), said.bubble())
                        .withCssClass(MessageListComponent.SUB_AGENT_CSS))
                .action(deleteFromHere(m));
    }

    /** Sub-agent sessions are not cleaned up. */
    private UiAction deleteFromHere(ManagedMessage m) {
        return UiAction.icon("delete-" + m.id(), "Delete from here").icon("trash-2")
                .style(UiAction.Style.DANGER)
                .confirm("Delete this message and all following messages?")
                .onClick(trigger(on(ChatUiController.class)
                        .deleteMessages(sessionId.value(), m.sequence(), Integer.MAX_VALUE, null)));
    }
    /**
     * An attachment shown to the assistant again is not the user's message,
     * and the picture is already in the bubble it came with: one muted line.
     */
    private UiList.Item reshownItem(ManagedMessage m) {
        Object name = m.message().metadata().get(ATTACHMENT);
        String line = icon("repeat") + " *" + markdownSafe(MarkdownText.safe(name == null ? "attachment" : name.toString()))
                + "* shown to the assistant again  [" + timeFormat.format(m.sentAt()) + "]";
        return UiList.Item.of(m.id(), "")
                .content(UiMarkdown.of("msg-" + m.id(), line).withCssClass("reshown-message"));
    }

    /** " · 42 tok" for a single message; empty when not counted. */
    private String messageTokenSuffix(ManagedMessage m) {
        int t = m.tokens().orElse(0);
        if (t <= 0) return "";
        return "  ·  " + String.format("%,d", t) + " tok";
    }}
