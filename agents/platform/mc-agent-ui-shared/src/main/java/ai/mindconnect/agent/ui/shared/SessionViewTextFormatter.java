package ai.mindconnect.agent.ui.shared;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Shared by chat and admin session views: time format and one-line preview text. */
public final class SessionViewTextFormatter {

    public static final DateTimeFormatter DT_FMT =
            DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());

    private SessionViewTextFormatter() {}

    public static String previewOf(String text) {
        if (text == null) return "";
        String oneLine = text.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= 120 ? oneLine : oneLine.substring(0, 117) + "…";
    }

    public static String codeBlock(String body, String lang) {
        String fence = lang != null ? "```" + lang : "```";
        return fence + "\n" + (body == null ? "" : body) + "\n```";
    }
}
