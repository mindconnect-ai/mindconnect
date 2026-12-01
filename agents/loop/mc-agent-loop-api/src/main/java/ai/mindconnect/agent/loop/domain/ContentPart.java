package ai.mindconnect.agent.loop.domain;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Locale;

/**
 * One typed part of a {@link TurnMessage}'s content: a run of text, or media
 * a multimodal model reads next to it. The loop never looks inside a part —
 * it carries them from the {@code TurnJournal} to the {@code ModelGateway},
 * which renders each for its model or replaces it with a placeholder when
 * the model cannot read that kind.
 *
 * <p>The same shape as the agent protocol's content parts, so the API edge
 * maps one to one; this module cannot depend on that vocabulary.
 */
public sealed interface ContentPart {

    record Text(String text) implements ContentPart { }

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
            return of(new MediaSource.Inline(Base64.getEncoder().encodeToString(data), mediaType));
        }

        /**
         * An image read from {@code file}, named after it; the media type follows from the file's
         * extension: png, jpg or jpeg, gif, webp.
         *
         * @throws IllegalArgumentException for a file of another extension
         * @throws UncheckedIOException     when the file cannot be read
         */
        public static Image of(Path file) {
            String name = file.getFileName().toString();
            String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
            String mediaType = switch (extension) {
                case "png" -> "image/png";
                case "jpg", "jpeg" -> "image/jpeg";
                case "gif" -> "image/gif";
                case "webp" -> "image/webp";
                default -> throw new IllegalArgumentException(
                        "Not an image a model reads: " + name + " (png, jpg, gif or webp)");
            };
            try {
                byte[] data = Files.readAllBytes(file);
                return new Image(new MediaSource.Inline(Base64.getEncoder().encodeToString(data), mediaType),
                        Detail.AUTO, name);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        /** Resolution hint for the vision encoder. */
        public enum Detail { AUTO, LOW, HIGH }
    }

    /**
     * Audio. The media type travels with the source:
     * {@link MediaSource.Inline#mediaType()} for inline data, resolved by the
     * file store for {@link MediaSource.FileId} sources.
     */
    record Audio(MediaSource source) implements ContentPart { }

    /**
     * A document (PDF, text file, …). {@code name} is the display filename,
     * also used by models that cite the document.
     */
    record Document(MediaSource source, String name) implements ContentPart { }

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
