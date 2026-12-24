package ai.mindconnect.agent.api.service.file;

import java.util.List;

import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;

/**
 * Where a stored file is used, so a client can warn before it is deleted: the caller's {@code chats} that have
 * it attached or indexed, and the vector {@code stores} the caller may read that list it.
 */
public record FileUsageView(List<Chat> chats, List<String> stores) {

    /** A chat by its session id, with its {@code title} where it has one. */
    public record Chat(String id, String title) {
    }

    static FileUsageView of(String fileId, FileUsageService.FileUsage usage) {
        return new FileUsageView(
                usage.chatsOf(fileId).stream().map(FileUsageView::chat).toList(),
                usage.storesOf(fileId).stream().map(VectorStoreDefinition::name).toList());
    }

    private static Chat chat(ManagedSession session) {
        return new Chat(session.id().value(), session.title().orElse(null));
    }
}
