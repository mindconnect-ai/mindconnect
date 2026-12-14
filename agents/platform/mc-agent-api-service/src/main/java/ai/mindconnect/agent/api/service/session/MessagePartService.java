package ai.mindconnect.agent.api.service.session;

import java.util.Locale;
import java.util.function.Function;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.file.ReadableFileService;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.filestore.domain.StoredFile;

/** The parts of a message the caller sends with files: each a stored file the caller may read, as the kind it names. */
final class MessagePartService {

    private final ReadableFileService readableFiles;

    MessagePartService(ReadableFileService readableFiles) {
        this.readableFiles = readableFiles;
    }

    /** Each part of a message {@code caller} sends as {@link #partOf} makes it. */
    Function<SubmitTurnRequest.Part, ContentPart> partsOf(UserId caller) {
        return part -> partOf(part.fileId(), part.kind(), caller);
    }

    /**
     * A stored file as a part of a message: {@code image} for the picture, {@code file} (or {@code document}) for
     * the document. A file the caller may not read is unknown here, like an id that was never uploaded: sending it
     * to the model would hand its content to the caller.
     *
     * @throws IllegalArgumentException for no id, an unknown or unreadable file, or another kind
     */
    ContentPart partOf(String fileId, String kind, UserId caller) {
        if (fileId == null || fileId.isBlank()) {
            throw new IllegalArgumentException("A part needs a fileId — upload via POST /api/files first");
        }
        StoredFile stored = readableFiles.find(fileId, caller).orElseThrow(() -> new IllegalArgumentException(
                "Unknown fileId '" + fileId + "' — upload via POST /api/files first"));
        ContentPart.MediaSource source = new ContentPart.MediaSource.FileId(stored.id().value());
        return switch (kind == null ? "" : kind.toLowerCase(Locale.ROOT)) {
            case "image" -> new ContentPart.Image(source, ContentPart.Image.Detail.AUTO, stored.name());
            case "file", "document" -> new ContentPart.Document(source, stored.name());
            default -> throw new IllegalArgumentException("Unknown part kind '" + kind + "' — use image or file");
        };
    }
}
