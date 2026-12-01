package ai.mindconnect.chatui.ui;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Time format and text helpers the chat and the admin session views share.
 * Kept tiny on purpose — anything that grows here either belongs in
 * a dedicated assembler or in a domain helper.
 */
public final class SessionUiCommons {

    /** Time formatter used in conversation, memory and trace headers. */
    public static final DateTimeFormatter DT_FMT =
            DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());

    private SessionUiCommons() {}

    /**
     * Squashes whitespace and truncates {@code s} to 120 chars (with an
     * ellipsis) so it fits one line in a list-item description.
     */
    public static String previewOf(String s) {
        if (s == null) return "";
        String oneLine = s.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= 120 ? oneLine : oneLine.substring(0, 117) + "…";
    }

    /** Wraps a body in a markdown code-fence with optional language hint. */
    public static String codeBlock(String body, String lang) {
        String fence = lang != null ? "```" + lang : "```";
        return fence + "\n" + (body == null ? "" : body) + "\n```";
    }
}
