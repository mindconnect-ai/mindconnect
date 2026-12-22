package ai.mindconnect.agent.chat.ui.session;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.Session;

/**
 * The chats branched off in the tree of the chat shown, for the history's rows under their parent.
 * The history lists the chats at the top only; a branch is a child session, and the children a
 * sub-agent's call opened are none of the user's chats.
 */
final class ChatForkTree {

    private ChatForkTree() {
    }

    static Map<SessionId, List<ManagedSession>> around(SessionManagement sessionManagement, ManagedSession shown) {
        ManagedSession root = root(sessionManagement, shown);
        Map<SessionId, List<ManagedSession>> branches = new LinkedHashMap<>();
        Set<SessionId> visited = new HashSet<>(List.of(root.id()));
        ArrayDeque<SessionId> frontier = new ArrayDeque<>(List.of(root.id()));
        while (!frontier.isEmpty()) {
            SessionId parent = frontier.poll();
            List<ManagedSession> found = sessionManagement.getChildSessions(parent).stream()
                    .filter(child -> !child.metadata().containsKey(Session.PARENT_TOOL_CALL_ID))
                    .filter(child -> visited.add(child.id()))
                    .toList();
            if (!found.isEmpty()) {
                branches.put(parent, found);
                found.forEach(child -> frontier.add(child.id()));
            }
        }
        return branches;
    }

    static ManagedSession root(SessionManagement sessionManagement, ManagedSession session) {
        Set<SessionId> seen = new HashSet<>();
        ManagedSession root = session;
        while (seen.add(root.id()) && isBranch(root)) {
            Optional<ManagedSession> parent = sessionManagement.findSession(root.parentId().orElseThrow());
            if (parent.isEmpty()) {
                break;
            }
            root = parent.get();
        }
        return root;
    }

    static boolean isBranch(ManagedSession session) {
        return session.parentId().isPresent() && !session.metadata().containsKey(Session.PARENT_TOOL_CALL_ID);
    }
}
