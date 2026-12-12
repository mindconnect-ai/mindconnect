package ai.mindconnect.agent.ui.shared;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Time format and text helpers the chat and the admin session views share.
 */
public final class SessionViewTextFormatter {

    public static final DateTimeFormatter DT_FMT =
            DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());

    private SessionViewTextFormatter() {}

    /** One line for a list-item description. */
    public static String previewOf(String s) {
        if (s == null) return "";
        String oneLine = s.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= 120 ? oneLine : oneLine.substring(0, 117) + "…";
    }

    public static String codeBlock(String body, String lang) {
        String fence = lang != null ? "```" + lang : "```";
        return fence + "\n" + (body == null ? "" : body) + "\n```";
    }
}
