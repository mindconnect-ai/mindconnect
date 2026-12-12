package ai.mindconnect.agent.admin.ui.vectorstore;

import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiUploaded;
import ai.mindconnect.ui.endpoint.UiUploadedFile;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.FileUsageService;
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
    public static final String UPLOAD_FIELD = "vs-files-upload";

    private final FileStore fileStore;
    private final FileUsageService fileUsage;
    private final VectorStoreUiService overview;

    public StoredFileUiService(FileStore fileStore, FileUsageService fileUsage, VectorStoreUiService overview) {
        this.fileStore = fileStore;
        this.fileUsage = fileUsage;
        this.overview = overview;
    }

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
        return overview.overview("files");
    }

    @UiGet("/{id}/content")
    public UiResponse download(String id, @UiValue UserId caller) {
        StoredFile file = readable(id, caller).orElseThrow(() -> DomainException.notFound("File", id));
        return UiResponse.file(file.name(), file.contentType(), -1, () -> fileStore.content(file.id()));
    }

    @UiGet("/{id}/usage")
    public UiPatch usage(String id, @UiValue UserId caller) {
        StoredFile file = readable(id, caller).orElse(null);
        if (file == null) {
            return UiPatch.of().toast(UiToast.error("There is no file '" + id + "'."));
        }
        return DialogPatch.open(new FileUsageDialogComponent(file, fileUsage.of(caller)).render());
    }

    @UiDelete("/{id}")
    public UiPage delete(String id, @UiValue UserId caller) throws IOException {
        var fileId = fileIdOf(id).orElse(null);
        if (fileId == null || fileStore.find(fileId).filter(f -> f.createdBy(caller.value())).isEmpty()) {
            return overview.overview("files").toast(UiToast.error("Only the user who uploaded a file can delete it."));
        }
        fileStore.delete(fileId);
        return overview.overview("files");
    }

    private Optional<StoredFile> readable(String id, UserId caller) {
        return fileIdOf(id).flatMap(fileStore::find).filter(f -> f.readableBy(caller.value()));
    }

    private static Optional<FileId> fileIdOf(String id) {
        try {
            return Optional.of(FileId.of(id));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
