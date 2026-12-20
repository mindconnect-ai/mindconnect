package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.management.domain.ManagedSession;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.TreeSet;

/**
 * Chat UI: the section of the history a person filed a chat under. The name is kept on the chat itself, so a
 * section needs no store of its own and is gone with the last chat that leaves it.
 */
public final class ChatSection {

    /** Metadata key of the section's name; absent or blank for a chat that stands among the recent ones. */
    public static final String KEY = "chatSection";

    private ChatSection() {
    }

    public static Optional<String> of(ManagedSession chat) {
        return chat.metadata().get(KEY) instanceof String name && !name.isBlank()
                ? Optional.of(name.trim()) : Optional.empty();
    }

    /** The sections these chats stand in, in the order the history lists them. */
    public static List<String> names(List<ManagedSession> chats) {
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        chats.forEach(chat -> of(chat).ifPresent(names::add));
        return List.copyOf(names);
    }

    /** The section of these chats whose entry in the history has this id. */
    public static Optional<String> withId(List<ManagedSession> chats, String id) {
        return names(chats).stream().filter(name -> id(name).equals(id)).findFirst();
    }

    /** Whether the chat stands in the section of this name, however either is cased. */
    public static boolean holds(String section, ManagedSession chat) {
        return of(chat).filter(section::equalsIgnoreCase).isPresent();
    }

    /** The id of the section's entry in the history: the same for a name however it is cased, and never a chat row's. */
    static String id(String name) {
        return "chatsection-" + Integer.toHexString(name.toLowerCase(Locale.ROOT).hashCode());
    }
}
