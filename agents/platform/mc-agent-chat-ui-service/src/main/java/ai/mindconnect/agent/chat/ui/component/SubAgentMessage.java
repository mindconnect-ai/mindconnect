package ai.mindconnect.agent.chat.ui.component;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a sub-agent's session said into the chat of the session that started it: the answer of a
 * run in the background, under {@code [sub-agent session <name>]}, or a {@code send_to_parent}
 * message, under {@code [Message from sub-session <id>]}. The runtime hands both to the parent as
 * user messages marked only by that first line, so that line is what tells them from the user's own.
 *
 * @param from the sub-agent's session name, or the sub-session's id
 * @param text what it said, without the first line
 */
public record SubAgentMessage(String from, String text) {

    private static final Pattern FIRST_LINE =
            Pattern.compile("\\A\\[(?:sub-agent session|Message from sub-session) ([^\\]\\n]+)]\\n+");

    /** Empty for a message of the user's own. */
    public static Optional<SubAgentMessage> of(String userText) {
        if (userText == null) return Optional.empty();
        Matcher matcher = FIRST_LINE.matcher(userText);
        if (!matcher.lookingAt()) return Optional.empty();
        return Optional.of(new SubAgentMessage(matcher.group(1).strip(), userText.substring(matcher.end())));
    }

    /** Its markdown, safe as the user's text is made safe. */
    public String bubble() {
        return MarkdownText.safe(text);
    }

    /** The speaker line of its bubble. */
    public String speaker() {
        return "↳ " + from;
    }
}
