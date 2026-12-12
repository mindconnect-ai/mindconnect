package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ui.rest.ChatComposer;
import ai.mindconnect.agent.chat.ui.rest.ChatUiController;
import ai.mindconnect.ui.model.UiMenuButton;
import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.ui.model.UiText;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;

/** Chat UI: the composer's "+" menu for files, images, tools and sub-agents, with their counts as badges. */
public final class ChatPlusMenuComponent {

    private ChatPlusMenuComponent() {}

    public static final String CSS_CLASS = "chat-plus";

    public static String id(SessionId sessionId) {
        return "chat-plus-" + sessionId.value();
    }

    public record Counts(int documents, int images, int tools, int subAgents) {
        public static final Counts NONE = new Counts(0, 0, 0, 0);

        public int files() {
            return documents + images;
        }
    }

    public static String countId(SessionId sessionId) {
        return id(sessionId) + "-count";
    }

    public static final String COUNT_CSS_CLASS = "chat-plus-count";

    public static UiText fileCount(SessionId sessionId, Counts counts) {
        String files = count(counts.files());
        if (files == null) return null;
        return UiText.of(countId(sessionId), files).<UiText>withCssClass(COUNT_CSS_CLASS);
    }

    public static UiMenuButton menu(SessionId sessionId, Counts counts) {
        var menu = UiMenuButton.of(id(sessionId));
        menu.icon("plus");
        menu.align(UiMenuButton.Align.START);
        menu.setTitle("Add files, tools or a sub-agent");
        menu.withCssClass(CSS_CLASS);

        menu.item(UiMenuItem.of("plus-files", "Upload files").icon("paperclip")
                .badge(count(counts.documents()))
                .onClick(trigger(on(ChatUiController.class)
                        .attachDialog(sessionId.value(), null, null))));
        menu.item(UiMenuItem.of("plus-images", "Add images").icon("image")
                .badge(count(counts.images()))
                .onClick(trigger(on(ChatUiController.class)
                        .attachDialog(sessionId.value(), ChatComposer.ATTACH_IMAGES, null))));
        menu.item(UiMenuItem.divider());
        menu.item(UiMenuItem.of("plus-tools", "Tools").icon("wrench")
                .badge(count(counts.tools()))
                .onClick(trigger(on(ChatUiController.class)
                        .toolsDialog(sessionId.value(), null))));
        menu.item(UiMenuItem.of("plus-agents", "Sub-agents").icon("bot")
                .badge(count(counts.subAgents()))
                .onClick(trigger(on(ChatUiController.class)
                        .subAgentsDialog(sessionId.value(), null))));
        return menu;
    }

    private static String count(int value) {
        return value <= 0 ? null : String.valueOf(value);
    }
}
