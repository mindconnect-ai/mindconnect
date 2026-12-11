package ai.mindconnect.agent.admin.ui.route;

import ai.mindconnect.ui.model.UiTrigger;

/**
 * Where a stored file's bytes are downloaded: a controller answers it, not an endpoint, because the content type a
 * file was stored with is served as bytes when it does not parse. {@link RoutePath#ROW_ID} for a table row.
 */
public final class StoredFileContentRoute {

    public static final String PATH = "/admin/vector-stores/files/{id}/content";

    private StoredFileContentRoute() {
    }

    /** The file's bytes, in a tab of their own. */
    public static UiTrigger trigger(String id) {
        return UiTrigger.openInTab(PATH.replace("{id}", RoutePath.segment(id)));
    }
}
