package ai.mindconnect.agent.loop.domain;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/**
 * One typed part of a {@link TurnMessage}'s content: a run of text, or media
 * a multimodal model reads next to it. The loop never looks inside a part —
 * it carries them from the {@code TurnJournal} to the {@code ModelGateway},
 * which renders each for its model or replaces it with a placeholder when
 * the model cannot read that kind.
 *
 * <p>May grow in a minor release: a new kind may join this family. A {@code switch} over it outside this
 * SDK should have a {@code default} branch, so code compiled against this version keeps working.
 */
public sealed interface ContentPart {

    /** A run of text; the shorthand for {@code new Text(text)}. */
    static Text text(String text) {
        return new Text(text);
    }

    record Text(String text) implements ContentPart { }

    /**
     * A file read as the part its extension says: an {@link Image} for png, jpg, gif or webp,
     * {@link Audio} for mp3, wav, m4a, ogg, webm or flac, else a {@link Document}.
     *
     * @throws IllegalArgumentException for a file of an extension no model reads
     * @throws UncheckedIOException     when the file cannot be read
     */
    static ContentPart file(Path file) {
        String mediaType = mediaTypeOf(file);
        if (List.of("image/png", "image/jpeg", "image/gif", "image/webp").contains(mediaType)) {
            return Image.of(file);
        }
        return mediaType.startsWith("audio/") ? Audio.of(file) : Document.of(file);
    }

    /**
     * An image.
     *
     * @param detail vision-encoder hint; {@link Detail#AUTO} when unset
     * @param name   the display filename, as a {@link Document} has one;
     *               {@code null} for an image nobody named
     */
    record Image(MediaSource source, Detail detail, String name) implements ContentPart {

        public static Image of(MediaSource source) {
            return new Image(source, Detail.AUTO, null);
        }

        /** An image from its bytes, e.g. {@code image/png}: carried inline, encoded here. */
        public static Image of(byte[] data, String mediaType) {
            return of(inline(data, mediaType));
        }

        /**
         * An image read from {@code file}, named after it; the media type follows from the file's
         * extension: png, jpg or jpeg, gif, webp.
         *
         * @throws IllegalArgumentException for a file of another extension
         * @throws UncheckedIOException     when the file cannot be read
         */
        public static Image of(Path file) {
            String mediaType = mediaTypeOf(file);
            if (!List.of("image/png", "image/jpeg", "image/gif", "image/webp").contains(mediaType)) {
                throw new IllegalArgumentException(
                        "Not an image a model reads: " + file.getFileName() + " (png, jpg, gif or webp)");
            }
            return new Image(inline(read(file), mediaType), Detail.AUTO, file.getFileName().toString());
        }

        /** Resolution hint for the vision encoder. */
        public enum Detail { AUTO, LOW, HIGH }
    }

    /**
     * Audio. The media type travels with the source:
     * {@link MediaSource.Inline#mediaType()} for inline data, resolved by the
     * file store for {@link MediaSource.FileId} sources.
     */
    record Audio(MediaSource source) implements ContentPart {

        /** Audio from its bytes, e.g. {@code audio/mpeg}: carried inline, encoded here. */
        public static Audio of(byte[] data, String mediaType) {
            return new Audio(inline(data, mediaType));
        }

        /**
         * Audio read from {@code file}; the media type follows from the file's extension: mp3, wav,
         * m4a, ogg, webm, flac.
         *
         * @throws IllegalArgumentException for a file of another extension
         * @throws UncheckedIOException     when the file cannot be read
         */
        public static Audio of(Path file) {
            String mediaType = mediaTypeOf(file);
            if (!mediaType.startsWith("audio/")) {
                throw new IllegalArgumentException(
                        "Not audio a model reads: " + file.getFileName() + " (mp3, wav, m4a, ogg, webm or flac)");
            }
            return of(read(file), mediaType);
        }
    }

    /**
     * A document (PDF, text file, …). {@code name} is the display filename,
     * also used by models that cite the document.
     */
    record Document(MediaSource source, String name) implements ContentPart {

        /** A document from its bytes, e.g. {@code application/pdf}: carried inline, encoded here. */
        public static Document of(byte[] data, String mediaType, String name) {
            return new Document(inline(data, mediaType), name);
        }

        /** A document from its bytes with no name of its own, as an image or audio has none: named {@code document}. */
        public static Document of(byte[] data, String mediaType) {
            return of(data, mediaType, "document");
        }

        /**
         * A document read from {@code file}, named after it; the media type follows from the file's
         * extension: pdf, txt, md, csv, html, json.
         *
         * @throws IllegalArgumentException for a file of another extension
         * @throws UncheckedIOException     when the file cannot be read
         */
        public static Document of(Path file) {
            String mediaType = mediaTypeOf(file);
            if (!List.of("application/pdf", "text/plain", "text/markdown", "text/csv", "text/html", "application/json")
                    .contains(mediaType)) {
                throw new IllegalArgumentException(
                        "Not a document a model reads: " + file.getFileName() + " (pdf, txt, md, csv, html or json)");
            }
            return of(read(file), mediaType, file.getFileName().toString());
        }
    }

    /** The media type a file's extension stands for; {@code application/octet-stream} for one not known here. */
    static String mediaTypeOf(Path file) {
        return switch (extension(file)) {
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            case "gif" -> "image/gif";
            case "webp" -> "image/webp";
            case "bmp" -> "image/bmp";
            case "ico" -> "image/x-icon";
            case "svg" -> "image/svg+xml";
            case "mp3" -> "audio/mpeg";
            case "wav" -> "audio/wav";
            case "m4a" -> "audio/mp4";
            case "ogg" -> "audio/ogg";
            case "webm" -> "audio/webm";
            case "flac" -> "audio/flac";
            case "pdf" -> "application/pdf";
            case "json" -> "application/json";
            case "txt" -> "text/plain";
            case "md" -> "text/markdown";
            case "csv" -> "text/csv";
            case "tsv" -> "text/tab-separated-values";
            case "html", "htm" -> "text/html";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation";
            default -> "application/octet-stream";
        };
    }

    private static MediaSource.Inline inline(byte[] data, String mediaType) {
        return new MediaSource.Inline(Base64.getEncoder().encodeToString(data), mediaType);
    }

    /** The file's extension in lower case; empty for a name without a dot. */
    private static String extension(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static byte[] read(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Where media bytes live. Exactly one of three shapes instead of nullable
     * fields on every media part.
     */
    sealed interface MediaSource {

        /** Fetchable location; whoever renders the part downloads at use time. */
        record Url(String url) implements MediaSource { }

        /** Reference into the file store. */
        record FileId(String fileId) implements MediaSource { }

        /**
         * Inline payload, base64-encoded. A {@code String} rather than
         * {@code byte[]} keeps record value semantics: array fields compare
         * by identity.
         */
        record Inline(String base64Data, String mediaType) implements MediaSource { }
    }
}
