package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiUploaded;
import ai.mindconnect.ui.endpoint.UiUploadedFile;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.admin.ui.component.FileUsageDialogComponent;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.service.FileUsageService;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * The files tab of the vector stores screen: the stored files the Files API
 * gives the signed-in user — their own and those stored before creators were
 * recorded. Only a file's uploader deletes it.
 */
@UiEndpoint(name = "StoredFile", value = StoredFileUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class StoredFileUiService {

    public static final String API = "/admin/vector-stores/files";
    /** The field of the files tab's upload. */
    public static final String UPLOAD_FIELD = "vs-files-upload";

    private final FileStore fileStore;
    private final FileUsageService fileUsage;
    private final VectorStoreOverview overview;

    public StoredFileUiService(FileStore fileStore, FileUsageService fileUsage, VectorStoreOverview overview) {
        this.fileStore = fileStore;
        this.fileUsage = fileUsage;
        this.overview = overview;
    }

    /**
     * The files of the {@value #UPLOAD_FIELD} field are stored as {@code creator}'s files — the file store records
     * who put them there.
     */
    @UiPost("/upload")
    public UiPage upload(@UiUploaded(value = UPLOAD_FIELD, required = true) List<UiUploadedFile> files,
                         @UiValue UserId creator) {
        for (UiUploadedFile file : files) {
            try (var content = file.content().open()) {
                fileStore.save(file.name(), file.contentType(), content, creator.value());
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException("Upload failed: " + e.getMessage(), e);
            }
        }
        return overview.page("files");
    }

    /**
     * What the Files API would give {@code caller}, as an attachment: the Files API takes bearer tokens only, so the
     * browser downloads here, with its session.
     */
    @UiGet("/{id}/content")
    public UiResponse download(String id, @UiValue UserId caller) {
        StoredFile file = readable(id, caller).orElseThrow(() -> DomainException.notFound("File", id));
        return UiResponse.file(file.name(), file.contentType(), -1, () -> fileStore.content(file.id()));
    }

    /** Where the file is used, as a dialog over the files tab. */
    @UiGet("/{id}/usage")
    public UiPatch usage(String id, @UiValue UserId caller) {
        StoredFile file = readable(id, caller).orElse(null);
        if (file == null) {
            return UiPatch.of().toast(UiToast.error("There is no file '" + id + "'."));
        }
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(FileUsageDialogComponent.ID))
                .patch(UiPatch.Operation.append("sui-dialogs",
                        new FileUsageDialogComponent(file, fileUsage.of(caller)).render()));
    }

    /** Only the uploader deletes a file — the Files API's rule; a file without a creator stays. */
    @UiDelete("/{id}")
    public UiPage delete(String id, @UiValue UserId caller) throws IOException {
        var fileId = fileIdOf(id).orElse(null);
        if (fileId == null || fileStore.find(fileId).filter(f -> f.createdBy(caller.value())).isEmpty()) {
            return overview.page("files").toast(UiToast.error("Only the user who uploaded a file can delete it."));
        }
        fileStore.delete(fileId);
        return overview.page("files");
    }

    private Optional<StoredFile> readable(String id, UserId caller) {
        return fileIdOf(id).flatMap(fileStore::find).filter(f -> f.readableBy(caller.value()));
    }

    /** A malformed id names no file, as an unknown one does. */
    private static Optional<FileId> fileIdOf(String id) {
        try {
            return Optional.of(FileId.of(id));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
