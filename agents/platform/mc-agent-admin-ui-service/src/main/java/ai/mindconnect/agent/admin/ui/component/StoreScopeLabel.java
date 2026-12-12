package ai.mindconnect.agent.admin.ui.component;

import ai.mindconnect.vectorstore.domain.StoreScope;

/** A store's scope as the vector store screens show it: {@code GLOBAL}, or {@code SESSION}/{@code AGENT} and whose. */
public final class StoreScopeLabel {

    private StoreScopeLabel() {
    }

    public static String of(StoreScope scope) {
        return switch (scope) {
            case StoreScope.Global global -> "GLOBAL";
            case StoreScope.Agent agent -> "AGENT (" + shortRef(agent.id().value()) + ")";
            case StoreScope.Session session -> "SESSION (" + shortRef(session.id().value()) + ")";
        };
    }

    private static String shortRef(String ref) {
        return ref.length() > 12 ? ref.substring(0, 12) + "…" : ref;
    }
}
