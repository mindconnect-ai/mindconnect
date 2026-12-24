package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.chat.ui.command.ChatCommandOffer;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiSuggestion;

import java.util.List;

/** The composer's message field, with the commands and skills it offers once a slash is typed. */
public final class ChatMessageField {

    public static final String ID = "message";

    private final List<ChatCommandOffer> commands;

    public ChatMessageField(List<ChatCommandOffer> commands) {
        this.commands = commands;
    }

    public UiField render(String value) {
        return withSlashSuggestions(UiField.textarea(ID, "Message", value)
                .asEditable().asRequired()
                .placeholder("Ask anything \u2026")
                .submitOnEnter());
    }

    private UiField withSlashSuggestions(UiField messageField) {
        if (commands.isEmpty()) return messageField;
        return messageField.suggest("/", commands.stream()
                .map(command -> UiSuggestion.of(command.value(), command.description()).group(command.group()))
                .toList());
    }
}
