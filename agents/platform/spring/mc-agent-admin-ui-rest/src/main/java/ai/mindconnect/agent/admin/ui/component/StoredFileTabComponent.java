package ai.mindconnect.agent.admin.ui.component;

import ai.mindconnect.agent.admin.ui.route.RoutePath;
import ai.mindconnect.agent.admin.ui.route.StoredFileContentRoute;
import ai.mindconnect.agent.admin.ui.route.StoredFileUiServiceRoutes;
import ai.mindconnect.agent.api.rest.service.FileUsageService.FileUsage;
import ai.mindconnect.agent.chat.ui.UiComponent;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiTable;
import ai.mindconnect.ui.model.UiUpload;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The files tab of the vector stores overview: the file store's raw uploads, addressed by id and independent of any
 * store, with where each is used and an upload into the store.
 */
public final class StoredFileTabComponent implements UiComponent {

    private final List<StoredFile> files;
    private final FileUsage fileUsage;

    /** @param files the stored files the caller may read */
    public StoredFileTabComponent(List<StoredFile> files, FileUsage fileUsage) {
        this.files = files;
        this.fileUsage = fileUsage;
    }

    @Override
    public String id() {
        return "vs-files-tab";
    }

    @Override
    public UiStack render() {
        UiTable table = UiTable.of("vs-files-all", null).stackOnMobile(true)
                .column(UiTable.Column.text("fid", "Id"))
                .column(UiTable.Column.text("name", "Name"))
                .column(UiTable.Column.text("type", "Type"))
                .column(UiTable.Column.text("size", "Size"))
                .column(UiTable.Column.text("created", "Uploaded"))
                .column(UiTable.Column.text("used", "Used in"))
                .rowAction(UiAction.secondary("usage", "Used in…").icon("link")
                        .onClick(StoredFileUiServiceRoutes.usageRow()))
                .rowAction(UiAction.secondary("download", "Download").icon("download")
                        .onClick(StoredFileContentRoute.trigger(RoutePath.ROW_ID)))
                .rowAction(UiAction.danger("delete", "Delete").icon("delete")
                        .confirm("Delete this file from the file store? The chats and stores that list it keep "
                                + "their entry until it is removed there.")
                        .onClick(StoredFileUiServiceRoutes.deleteRow()));
        for (StoredFile f : files) {
            table.row(Map.of(
                    "id", f.id().value(),
                    "fid", f.id().value(),
                    "name", f.name(),
                    "type", f.contentType() == null ? "" : f.contentType(),
                    "size", FileUsageDialogComponent.readableSize(f.size()),
                    "created", f.createdAt() == null ? "" : f.createdAt().toString()
                            .replace("T", " ").substring(0, 16),
                    "used", usedIn(f.id().value())));
        }
        var upload = UiUpload
                .of("vs-files-upload", "Upload to file store")
                .multiple()
                .hint("Stores the file and returns its id — attach to a chat via "
                        + "POST /api/sessions/{sessionId}/files, or ingest from a store page")
                .uploadTo(StoredFileUiServiceRoutes.UPLOAD.url());

        return UiStack.of(id()).gap(20)
                .child(table).child(upload);
    }

    /** "2 chats · 1 store", or a dash for a file nothing lists. */
    private String usedIn(String fileId) {
        int c = fileUsage.chatsOf(fileId).size();
        int s = fileUsage.storesOf(fileId).size();
        if (c == 0 && s == 0) return "—";
        List<String> parts = new ArrayList<>();
        if (c > 0) parts.add(c + (c == 1 ? " chat" : " chats"));
        if (s > 0) parts.add(s + (s == 1 ? " store" : " stores"));
        return String.join(" · ", parts);
    }
}
