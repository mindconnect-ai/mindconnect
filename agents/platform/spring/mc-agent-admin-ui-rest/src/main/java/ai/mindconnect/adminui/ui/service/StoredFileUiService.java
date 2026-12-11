package ai.mindconnect.adminui.ui.service;

import ai.mindconnect.adminui.ui.component.FileUsageDialogComponent;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agentrest.service.FileUsageService;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;

/**
 * The files tab of the vector stores screen: the stored files the Files API
 * gives the signed-in user — their own and those stored before creators were
 * recorded. Only a file's uploader deletes it.
 */
public class StoredFileUiService {

    private final FileStore fileStore;
    private final FileUsageService fileUsage;
    private final VectorStoreOverview overview;

    public StoredFileUiService(FileStore fileStore, FileUsageService fileUsage, VectorStoreOverview overview) {
        this.fileStore = fileStore;
        this.fileUsage = fileUsage;
        this.overview = overview;
    }

    /**
     * The uploads are stored as {@code creator}'s files — the file store records who put them there. Each comes with
     * its name, content type and a way to open its bytes, the three lists in step.
     */
    public UiPage upload(List<String> fileNames, List<String> contentTypes, List<Callable<InputStream>> files,
                         UserId creator) {
        for (int i = 0; i < files.size(); i++) {
            try (var content = files.get(i).call()) {
                fileStore.save(fileNames.get(i), contentTypes.get(i), content, creator.value());
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException("Upload failed: " + e.getMessage(), e);
            }
        }
        return overview.page("files");
    }

    /**
     * What the Files API would give {@code caller}: the Files API takes bearer tokens only, so the browser
     * downloads here, with its session.
     */
    public FileDownload download(String id, UserId caller) throws IOException {
        StoredFile file = readable(id, caller).orElseThrow(() -> DomainException.notFound("File", id));
        return new FileDownload(file.name(), file.contentType(), -1, false, fileStore.content(file.id()));
    }

    /** Where the file is used, as a dialog over the files tab. */
    public UiPatch usage(String id, UserId caller) {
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
    public UiPage delete(String id, UserId caller) throws IOException {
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
