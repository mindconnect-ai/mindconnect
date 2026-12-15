package ai.mindconnect.agent.api.service.session;

import java.util.Locale;

import ai.mindconnect.agent.api.service.file.FileApiService;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;

/**
 * The parts of a message the caller sends with files: each a stored file the runtime's file store shows the caller,
 * as the kind it names. A file the caller may not read is unknown, like an id that was never uploaded.
 */
final class MessagePartService {

    private final FileStore fileStore;

    MessagePartService(FileStore fileStore) {
        this.fileStore = fileStore;
    }

    ContentPart partOf(SubmitTurnRequest.Part part) {
        String fileId = part.fileId();
        if (fileId == null || fileId.isBlank()) {
            throw new IllegalArgumentException("A part needs a fileId — upload via POST /api/files first");
        }
        StoredFile stored = FileApiService.fileIdOf(fileId).flatMap(fileStore::find).orElseThrow(() -> new IllegalArgumentException(
                "Unknown fileId '" + fileId + "' — upload via POST /api/files first"));
        ContentPart.MediaSource source = new ContentPart.MediaSource.FileId(stored.id().value());
        String kind = part.kind();
        return switch (kind == null ? "" : kind.toLowerCase(Locale.ROOT)) {
            case "image" -> new ContentPart.Image(source, ContentPart.Image.Detail.AUTO, stored.name());
            case "file", "document" -> new ContentPart.Document(source, stored.name());
            default -> throw new IllegalArgumentException("Unknown part kind '" + kind + "' — use image or file");
        };
    }
}
