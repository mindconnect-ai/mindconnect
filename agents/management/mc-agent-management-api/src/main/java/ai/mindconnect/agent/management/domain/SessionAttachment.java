package ai.mindconnect.agent.management.domain;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * A file attached to a session.
 *
 * @param id        its id in the file store; empty for a file that is only
 *                  named
 * @param name      what the file is called in the session; a session holds
 *                  one file of a name
 * @param mediaType as it was recorded; empty where it is not known
 * @param path      where a copy lies on disk for the session's tools; empty
 *                  for a file without one
 * @param indexed   whether its content is in the session's search index;
 *                  never for an image, which goes with the next message
 */
public record SessionAttachment(Optional<String> id, String name, Optional<String> mediaType, long sizeBytes,
                                Optional<String> path, boolean indexed) {

    /**
     * By media type, or by extension when the upload recorded none or only
     * the generic {@code application/octet-stream} — what curl and some
     * drag-and-drop sources send for anything.
     */
    public boolean isImage() {
        return says() ? mediaType.orElseThrow().toLowerCase(Locale.ROOT).startsWith("image/")
                : List.of("png", "jpg", "jpeg", "gif", "webp").contains(extension());
    }

    /** The one document kind the vision-capable providers read inline. */
    public boolean isPdf() {
        return says() ? mediaType.orElseThrow().equalsIgnoreCase("application/pdf") : extension().equals("pdf");
    }

    public SessionAttachment withPath(String path) {
        return new SessionAttachment(id, name, mediaType, sizeBytes, Optional.of(path), indexed);
    }

    public SessionAttachment withIndexed(boolean indexed) {
        return new SessionAttachment(id, name, mediaType, sizeBytes, path, indexed);
    }

    private boolean says() {
        return mediaType.filter(type -> !type.isBlank() && !type.equalsIgnoreCase("application/octet-stream"))
                .isPresent();
    }

    private String extension() {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
