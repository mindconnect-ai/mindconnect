package ai.mindconnect.agent.migration.chat;

import java.time.Clock;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import ai.mindconnect.agent.migration.Migration;
import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.migration.keys.StoredDocuments.Kind;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The chat tells a new session by a mark it keeps in the session's metadata once it had the session on screen,
 * {@code chat.shownAt}, and lists the branches of a session whose metadata says {@code chat.branched}. The sessions
 * stored before that carry neither: each gets {@code chat.shownAt} with the time of this run, so none of them turns
 * up as new, and the session at the top of a tree with a branch in it gets {@code chat.branched}. Nothing else of a
 * session is touched, and a mark that is there is left, so a run that broke off runs again without harm.
 */
public final class ChatMarkMigration implements Migration {

    static final String SHOWN_AT = "chat.shownAt";
    static final String BRANCHED = "chat.branched";
    private static final String PARENT_TOOL_CALL_ID = "parentToolCallId";

    private final StoredDocuments documents;
    private final Clock clock;

    public ChatMarkMigration(StoredDocuments documents, Clock clock) {
        this.documents = documents;
        this.clock = clock;
    }

    @Override
    public String id() {
        return "sessions-carry-the-marks-of-the-chat";
    }

    @Override
    public String version() {
        return "0.9.1";
    }

    @Override
    public String migrate() {
        Map<String, String> parentOfBranch = new HashMap<>();
        documents.rewrite(Kind.SESSION, Set.of("parentId"), session -> {
            noteBranch(session, parentOfBranch);
            return false;
        });
        Set<String> branched = topsOf(parentOfBranch);
        String shownAt = clock.instant().toString();
        int sessions = documents.rewrite(Kind.SESSION, Set.of("id"), session -> mark(session, shownAt, branched));
        return "Marked " + sessions + " session(s) as shown, " + branched.size() + " of them as branched";
    }

    /** A stored session that is a branch — under another, and not opened by a sub-agent's call — with the session it is under. */
    static void noteBranch(ObjectNode session, Map<String, String> parentOfBranch) {
        JsonNode parent = session.path("parentId");
        if (parent.isTextual() && session.path("id").isTextual()
                && !session.path("metadata").has(PARENT_TOOL_CALL_ID)) {
            parentOfBranch.put(session.get("id").asText(), parent.asText());
        }
    }

    /** The sessions at the top of the trees the branches stand in. */
    static Set<String> topsOf(Map<String, String> parentOfBranch) {
        Set<String> tops = new HashSet<>();
        for (String branch : parentOfBranch.keySet()) {
            Set<String> passed = new HashSet<>();
            String top = branch;
            while (parentOfBranch.containsKey(top) && passed.add(top)) {
                top = parentOfBranch.get(top);
            }
            tops.add(top);
        }
        return tops;
    }

    /** A stored session: the marks in its metadata, where they are missing. */
    static boolean mark(ObjectNode session, String shownAt, Set<String> branched) {
        JsonNode stored = session.get("metadata");
        if (stored != null && !stored.isNull() && !stored.isObject()) {
            return false;
        }
        ObjectNode metadata = stored instanceof ObjectNode kept ? kept : session.putObject("metadata");
        boolean changed = false;
        if (!metadata.has(SHOWN_AT)) {
            metadata.put(SHOWN_AT, shownAt);
            changed = true;
        }
        if (branched.contains(session.path("id").asText()) && !metadata.has(BRANCHED)) {
            metadata.put(BRANCHED, true);
            changed = true;
        }
        return changed;
    }
}
