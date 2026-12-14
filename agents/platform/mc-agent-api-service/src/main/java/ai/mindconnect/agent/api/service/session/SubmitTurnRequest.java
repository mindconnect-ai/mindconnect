package ai.mindconnect.agent.api.service.session;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;

/**
 * The JSON body of {@code POST /api/sessions/{id}/chat}: the text, plus the
 * files sent with it — uploaded beforehand through {@code POST /api/files}
 * and referenced by id here, never carried inline. {@code kind} is
 * {@code image} or {@code file}; the file's name, media type and size come
 * from the store.
 */
public record SubmitTurnRequest(String message, List<Part> parts) {

    public record Part(String kind, String fileId) {}

    /**
     * The message as a turn takes it: its text, then each part as {@code fileParts} resolves it.
     *
     * @throws IllegalArgumentException for a message without text and parts, or a part {@code fileParts} refuses
     */
    public SessionTurnRequest toTurnRequest(Function<Part, ContentPart> fileParts) {
        List<ContentPart> files = Optional.ofNullable(parts).orElse(List.of()).stream().map(fileParts).toList();
        String text = Optional.ofNullable(message).orElse("");
        if (text.isBlank() && files.isEmpty()) {
            throw new IllegalArgumentException("A chat message needs text or at least one part");
        }
        List<ContentPart> all = new ArrayList<>();
        all.add(new ContentPart.Text(text));
        all.addAll(files);
        return SessionTurnRequest.of(all);
    }
}
