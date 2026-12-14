package ai.mindconnect.agent.chat.ui.file;

import java.util.Map;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.session.attachment.SessionAttachmentService;
import ai.mindconnect.agent.api.service.session.attachment.SessionChatStoreService;
import ai.mindconnect.agent.chat.ui.common.ChatComposer;
import ai.mindconnect.agent.chat.ui.common.OwnedChat;
import ai.mindconnect.agent.chat.ui.component.ChatAttachmentsComponent;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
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

    public static final String API = "/chat/sessions/{sessionId}";

    private static final String TEXT = "text/plain;charset=UTF-8";

    private final SessionAttachmentService sessionAttachmentService;
    private final SessionChatStoreService sessionChatStoreService;
    private final SessionManagement sessionManagement;
    private final SessionOwnership ownership;
    private final ChatComposer composer;
    private final ChatFileAccess fileAccess;

    public ChatFileUiService(SessionAttachmentService sessionAttachmentService,
                             SessionChatStoreService sessionChatStoreService, SessionManagement sessionManagement,
                             SessionOwnership ownership, ChatComposer composer, ChatFileAccess fileAccess) {
        this.sessionAttachmentService = sessionAttachmentService;
        this.sessionChatStoreService = sessionChatStoreService;
        this.sessionManagement = sessionManagement;
        this.ownership = ownership;
        this.composer = composer;
        this.fileAccess = fileAccess;
    }

    @UiGet("/attach-dialog")
    public UiResponse attachDialog(String sessionId,
                                   @UiQuery(fallback = ChatAttachmentsComponent.ATTACH_FILES) String kind,
                                   @UiValue UserId user) {
        return OwnedChat.patchOpened(ownership, sessionId, user, session -> composer.attachDialog(session, kind));
    }

    @UiPost("/chat-files")
    public UiResponse attach(String sessionId, @UiUploaded(value = "chat-attach", required = true)
                             List<UiUploadedFile> files, @UiValue UserId user) {
        return OwnedChat.opened(ownership, sessionId, user, session -> {
            UiPatch patch = UiPatch.of();
            for (UiUploadedFile file : files) {
                SessionAttachmentService.AttachResult result = upload(session, file, user);
                patch.toast(result.success()
                        ? UiToast.success(result.message()).title("File attached")
                        : UiToast.error(result.message()).title("Attach failed"));
            }
            attachmentsPanels(session).forEach(patch::patch);
            patch.patch(composer.refresh(session.sessionId()));
            return UiResponse.patch(patch);
        });
    }

    private SessionAttachmentService.AttachResult upload(ManagedSessionHandle chat, UiUploadedFile file, UserId user) {
        try (InputStream content = file.content().open()) {
            return sessionAttachmentService.upload(chat, file.name(), file.contentType(), content, user);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @UiDelete("/chat-files")
    public UiResponse detach(String sessionId, @UiQuery(value = "name", required = true) String fileName,
                             @UiValue UserId user) {
        return OwnedChat.opened(ownership, sessionId, user, session -> {
            sessionAttachmentService.detach(session, fileName);
            UiPatch patch = UiPatch.of();
            attachmentsPanels(session).forEach(patch::patch);
            return UiResponse.patch(patch
                    .patch(composer.refresh(session.sessionId()))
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

    private List<UiPatch.Operation> attachmentsPanels(ManagedSessionHandle session) {
        ManagedSession attachedTo = session.getManagedSession();
        List<SessionAttachment> files = attachedTo.attachments();
        Map<String, Long> chunks = sessionChatStoreService.indexedChunks(attachedTo);
        return Arrays.stream(ChatAttachmentsComponent.Kind.values())
                .map(kind -> UiPatch.Operation.replace(kind.panelId(),
                        ChatAttachmentsComponent.node(session.sessionId(), kind, files, chunks)))
                .toList();
    }

    private static String fileName(TurnMessage result) {
        String tool = result.metadata().get("toolName") instanceof String name ? name : "tool";
        return tool.replaceAll("[^A-Za-z0-9_.-]", "_") + "-result-" + result.id().replaceAll("[^A-Za-z0-9_.-]", "_")
                + ".txt";
    }
}
