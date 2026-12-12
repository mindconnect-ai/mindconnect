package ai.mindconnect.agent.chat.ui.file;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.chat.ui.common.ChatComposer;
import ai.mindconnect.agent.chat.ui.common.OwnedChat;
import ai.mindconnect.agent.chat.ui.component.ChatAttachmentsComponent;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiUploaded;
import ai.mindconnect.ui.endpoint.UiUploadedFile;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

/**
 * Chat UI attachments: attaches files to the caller's own chat, removes them, shows the files it holds and hands out
 * what a tool returned as a file; a chat or file that is not the caller's answers not found.
 */
@UiEndpoint(name = "ChatFile", value = ChatFileUiService.API, routes = "ai.mindconnect.agent.chat.ui.route")
public class ChatFileUiService {

    public static final String API = "/chat/api/sessions/{sessionId}";

    private static final String TEXT = "text/plain;charset=UTF-8";

    private final SessionFileService sessionFileService;
    private final SessionManagement sessionManagement;
    private final SessionOwnership ownership;
    private final ChatComposer composer;
    private final ChatFileAccess fileAccess;

    public ChatFileUiService(SessionFileService sessionFileService, SessionManagement sessionManagement,
                             SessionOwnership ownership, ChatComposer composer, ChatFileAccess fileAccess) {
        this.sessionFileService = sessionFileService;
        this.sessionManagement = sessionManagement;
        this.ownership = ownership;
        this.composer = composer;
        this.fileAccess = fileAccess;
    }

    @UiGet("/attach-dialog")
    public UiResponse attachDialog(String sessionId,
                                   @UiQuery(fallback = ChatAttachmentsComponent.ATTACH_FILES) String kind,
                                   @UiValue UserId user) {
        return OwnedChat.patch(ownership, sessionId, user, session -> composer.attachDialog(session.id(), kind));
    }

    @UiPost("/chat-files")
    public UiResponse attach(String sessionId, @UiUploaded(value = "chat-attach", required = true)
                             List<UiUploadedFile> files, @UiValue UserId user) {
        return OwnedChat.answer(ownership, sessionId, user, session -> {
            UiPatch patch = UiPatch.of();
            for (UiUploadedFile file : files) {
                SessionFileService.AttachResult result = upload(session.id(), file, user);
                patch.toast(result.success()
                        ? UiToast.success(result.message()).title("File attached")
                        : UiToast.error(result.message()).title("Attach failed"));
            }
            attachmentsPanels(session.id()).forEach(patch::patch);
            patch.patch(composer.refresh(session.id()));
            return UiResponse.patch(patch);
        });
    }

    private SessionFileService.AttachResult upload(SessionId chat, UiUploadedFile file, UserId user) {
        try (InputStream content = file.content().open()) {
            return sessionFileService.upload(chat, file.name(), file.contentType(), content, user);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @UiDelete("/chat-files")
    public UiResponse remove(String sessionId, @UiQuery(value = "file", required = true) String fileName,
                             @UiValue UserId user) {
        return OwnedChat.answer(ownership, sessionId, user, session -> {
            sessionFileService.deleteAttachment(session.id(), fileName);
            UiPatch patch = UiPatch.of();
            attachmentsPanels(session.id()).forEach(patch::patch);
            return UiResponse.patch(patch
                    .patch(composer.refresh(session.id()))
                    .toast(UiToast.success("Removed from the conversation.").title("File removed")));
        });
    }

    @UiGet(value = "/chat-files/{fileId}/content", download = true)
    public UiResponse content(String sessionId, String fileId, @UiValue UserId user) {
        return fileAccess.find(SessionId.of(sessionId), user, fileId)
                .<UiResponse>map(file -> UiResponse.file(file.name(), file.contentType(), file.size(),
                        () -> fileAccess.content(file)).inline().cacheFor(Duration.ofHours(1)))
                .orElseGet(UiResponse::notFound);
    }

    @UiGet(value = "/tool-results/{messageId}", download = true)
    public UiResponse toolResult(String sessionId, String messageId, @UiValue UserId user) {
        return OwnedChat.answer(ownership, sessionId, user, session -> sessionManagement.getMessages(session.id()).stream()
                .filter(message -> messageId.equals(message.id()))
                .map(ManagedMessage::message)
                .filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT)
                .findFirst()
                .<UiResponse>map(result -> {
                    byte[] text = result.text().getBytes(StandardCharsets.UTF_8);
                    return UiResponse.file(fileName(result), TEXT, text.length, () -> new ByteArrayInputStream(text));
                })
                .orElseGet(UiResponse::notFound));
    }

    private List<UiPatch.Operation> attachmentsPanels(SessionId sessionId) {
        var files = sessionFileService.attachments(sessionId);
        var chunks = sessionFileService.listAttachments(sessionId);
        return Arrays.stream(ChatAttachmentsComponent.Kind.values())
                .map(kind -> UiPatch.Operation.replace(kind.panelId(),
                        ChatAttachmentsComponent.node(sessionId, kind, files, chunks)))
                .toList();
    }

    private static String fileName(TurnMessage result) {
        String tool = result.metadata().get("toolName") instanceof String name ? name : "tool";
        return tool.replaceAll("[^A-Za-z0-9_.-]", "_") + "-result-" + result.id().replaceAll("[^A-Za-z0-9_.-]", "_")
                + ".txt";
    }
}
