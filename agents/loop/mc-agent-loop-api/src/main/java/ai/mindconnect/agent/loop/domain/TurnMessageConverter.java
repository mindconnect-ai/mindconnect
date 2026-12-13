package ai.mindconnect.agent.loop.domain;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.domain.ContentPart.MediaSource;

/**
 * A {@link TurnMessage} as a JSON object and back — the one line a message
 * is in a session file. Every part and every media source carries a
 * {@code kind}, so the data says what it holds without naming a Java class.
 *
 * <p>Plain maps and lists, no JSON library: the same shape goes into a
 * session file and into a task payload.
 */
public final class TurnMessageConverter {

    public Map<String, Object> toJson(TurnMessage message) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("id", message.id());
        json.put("turnId", message.turnId() == null ? null : message.turnId().value());
        json.put("type", message.type().name());
        json.put("content", contentToJson(message.content()));
        json.put("toolCalls", message.toolCalls().stream().map(call -> {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("callId", call.callId());
            entry.put("toolName", call.toolName());
            entry.put("arguments", call.arguments());
            entry.put("tool", call.tool());
            return entry;
        }).toList());
        json.put("metadata", message.metadata());
        return json;
    }

    @SuppressWarnings("unchecked")
    public TurnMessage fromJson(Map<String, Object> json) {
        return new TurnMessage(
                (String) json.get("id"),
                json.get("turnId") instanceof String turnId ? TurnId.of(turnId) : null,
                TurnMessage.Type.valueOf((String) json.get("type")),
                contentFromJson((List<Map<String, Object>>) json.get("content")),
                ((List<Map<String, Object>>) json.get("toolCalls")).stream()
                        // A call stored before calls carried their tool stands for its own name.
                        .map(call -> new ToolCall((String) call.get("callId"), (String) call.get("toolName"),
                                (Map<String, Object>) call.get("arguments"), (String) call.get("tool")))
                        .toList(),
                (Map<String, Object>) json.get("metadata"));
    }

    /** Content parts as JSON objects, each with its {@code kind}: what a message's {@code content} holds. */
    public List<Map<String, Object>> contentToJson(List<ContentPart> content) {
        return content.stream().map(TurnMessageConverter::partToJson).toList();
    }

    /** The parts {@link #contentToJson} wrote. */
    public List<ContentPart> contentFromJson(List<Map<String, Object>> parts) {
        return parts.stream().map(TurnMessageConverter::partFromJson).toList();
    }

    private static Map<String, Object> partToJson(ContentPart part) {
        return switch (part) {
            case ContentPart.Text text -> Map.of("kind", "text", "text", text.text());
            case ContentPart.Image image -> {
                Map<String, Object> json = new LinkedHashMap<>();
                json.put("kind", "image");
                json.put("source", sourceToJson(image.source()));
                json.put("detail", image.detail().name());
                if (image.name() != null) {
                    json.put("name", image.name());
                }
                yield json;
            }
            case ContentPart.Audio audio -> Map.of("kind", "audio", "source", sourceToJson(audio.source()));
            case ContentPart.Document document -> Map.of("kind", "document",
                    "source", sourceToJson(document.source()), "name", document.name());
        };
    }

    @SuppressWarnings("unchecked")
    private static ContentPart partFromJson(Map<String, Object> json) {
        String kind = (String) json.get("kind");
        return switch (kind) {
            case "text" -> new ContentPart.Text((String) json.get("text"));
            case "image" -> new ContentPart.Image(sourceFromJson((Map<String, Object>) json.get("source")),
                    ContentPart.Image.Detail.valueOf((String) json.get("detail")), (String) json.get("name"));
            case "audio" -> new ContentPart.Audio(sourceFromJson((Map<String, Object>) json.get("source")));
            case "document" -> new ContentPart.Document(
                    sourceFromJson((Map<String, Object>) json.get("source")), (String) json.get("name"));
            default -> throw new IllegalArgumentException("Unknown kind of content part: " + kind);
        };
    }

    private static Map<String, Object> sourceToJson(MediaSource source) {
        return switch (source) {
            case MediaSource.Url url -> Map.of("kind", "url", "url", url.url());
            case MediaSource.FileId file -> Map.of("kind", "file", "fileId", file.fileId());
            case MediaSource.Inline inline -> Map.of("kind", "inline",
                    "base64Data", inline.base64Data(), "mediaType", inline.mediaType());
        };
    }

    private static MediaSource sourceFromJson(Map<String, Object> json) {
        String kind = (String) json.get("kind");
        return switch (kind) {
            case "url" -> new MediaSource.Url((String) json.get("url"));
            case "file" -> new MediaSource.FileId((String) json.get("fileId"));
            case "inline" -> new MediaSource.Inline((String) json.get("base64Data"), (String) json.get("mediaType"));
            default -> throw new IllegalArgumentException("Unknown kind of media source: " + kind);
        };
    }
}
