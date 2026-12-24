package ai.mindconnect.agent.api.service.workspace;

import java.util.List;

import ai.mindconnect.agent.management.directory.SessionFileBrowser;

/**
 * One directory of a session's files: the {@code root} it lies under, its {@code path} below that root (empty for
 * the root itself) and its entries, folders first. {@code truncated} when there were more than are listed.
 */
public record WorkspaceListingView(String root, String path, List<SessionFileBrowser.Entry> entries,
                                   boolean truncated) {

    static WorkspaceListingView of(SessionFileBrowser.Listing listing) {
        return new WorkspaceListingView(listing.root().toString(), listing.path(), listing.entries(),
                listing.truncated());
    }
}
