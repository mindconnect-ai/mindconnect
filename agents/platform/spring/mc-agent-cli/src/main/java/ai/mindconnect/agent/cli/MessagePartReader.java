package ai.mindconnect.agent.cli;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.session.domain.TurnRequest;

/**
 * Reads a typed message as what the model gets: its text, and with it the images whose files the
 * text names. A terminal has no way to hand over a picture but its path — dragging a file into it
 * types the path — so a path to an image that exists is taken as "look at this". The text stays as
 * typed, path included, since the agent may want to open the file itself.
 */
final class MessagePartReader {

    /** A larger file is more likely a mistake than a screenshot, and is kept in the session for good. */
    static final long MAX_IMAGE_BYTES = 10L * 1024 * 1024;

    private static final String IMAGE = "\\.(?:png|jpe?g|gif|webp)";
    /** A path in quotes, or bare with its spaces escaped, as terminals type a dropped file; a sentence's punctuation may follow. */
    private static final Pattern IMAGE_PATH = Pattern.compile("(?i)(?<!\\S)(?:'([^']+" + IMAGE + ")'|\"([^\"]+" + IMAGE
            + ")\"|((?:\\\\ |\\S)+" + IMAGE + "))(?=[?!.,;:)]*(?:\\s|$))");

    private final Path workingDirectory;

    /** @param workingDirectory what a relative path is meant from */
    MessagePartReader(Path workingDirectory) {
        this.workingDirectory = workingDirectory;
    }

    /**
     * The message as a turn's question in {@code sessionId}.
     *
     * @throws IllegalArgumentException for an image too large to send
     */
    TurnRequest request(SessionId sessionId, String message) {
        List<ContentPart> parts = new ArrayList<>(List.of(ContentPart.text(message)));
        Matcher path = IMAGE_PATH.matcher(message);
        while (path.find()) {
            String written = path.group(1) != null ? path.group(1)
                    : path.group(2) != null ? path.group(2) : path.group(3).replace("\\ ", " ");
            file(written).map(this::image).ifPresent(parts::add);
        }
        return TurnRequest.of(sessionId, parts);
    }

    /** The file a written path names, when there is one; a word that merely ends like an image is text. */
    private Optional<Path> file(String written) {
        try {
            String expanded = written.startsWith("~/") ? System.getProperty("user.home") + written.substring(1) : written;
            Path file = workingDirectory.resolve(expanded).normalize();
            return Files.isRegularFile(file) ? Optional.of(file) : Optional.empty();
        } catch (InvalidPathException notAPath) {
            return Optional.empty();
        }
    }

    private ContentPart image(Path file) {
        try {
            if (Files.size(file) > MAX_IMAGE_BYTES) {
                throw new IllegalArgumentException(file.getFileName() + " is larger than "
                        + MAX_IMAGE_BYTES / (1024 * 1024) + " MB; not sent");
            }
            return ContentPart.Image.of(file);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file, e);
        }
    }
}
