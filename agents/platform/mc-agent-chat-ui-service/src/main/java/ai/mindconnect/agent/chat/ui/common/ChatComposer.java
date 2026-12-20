package ai.mindconnect.agent.chat.ui.common;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ui.stream.RunningTurnStreamRegistry;
import ai.mindconnect.agent.chat.ui.component.ChatAgent;
import ai.mindconnect.agent.chat.ui.component.ChatAttachmentsComponent;
import ai.mindconnect.agent.chat.ui.component.ChatFormComponent;
import ai.mindconnect.agent.chat.ui.component.ChatImagePreviewComponent;
import ai.mindconnect.agent.chat.ui.component.ChatMessageField;
import ai.mindconnect.agent.chat.ui.component.ChatShellComponent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiStack;

import java.util.List;

/**
 * Chat UI: redraws the composer whole, keeping Stop while a turn runs, after its counts or folder change, and
 * opens the attach dialog behind its "+".
 */
public final class ChatComposer {

    private final SessionManagement sessionManagement;
    private final AgentManagement agentManagement;
    private final SessionAttachmentService attachmentService;
    private final RunningTurnStreamRegistry runningTurnStreamRegistry;
    private final ChatSetup setup;

    public ChatComposer(SessionManagement sessionManagement, AgentManagement agentManagement,
                        SessionAttachmentService attachmentService, RunningTurnStreamRegistry runningTurnStreamRegistry, ChatSetup setup) {
        this.sessionManagement = sessionManagement;
        this.agentManagement = agentManagement;
        this.attachmentService = attachmentService;
        this.runningTurnStreamRegistry = runningTurnStreamRegistry;
        this.setup = setup;
    }

    public UiPatch.Operation refresh(SessionId sessionId) {
        return refresh(sessionManagement.getSession(sessionId));
    }

    public UiPatch.Operation refresh(ManagedSession session) {
        var agent = ChatAgent.effective(sessionManagement, agentManagement, session);
        boolean streaming = runningTurnStreamRegistry.findHandle(SessionOwnership.channelOf(session.id())).isPresent();
        var form = new ChatFormComponent(session.id(), ChatAgent.id(agent), streaming)
                .withModelLabel(setup.modelLabel(ChatAgent.model(agent)))
                .withAttachments(session.attachments())
                .withPendingImages(ChatImagePreviewComponent.pending(session.attachments(),
                        sessionManagement.getMessages(session.id())))
                .withAgentCounts(agent, setup.toolCatalog().names())
                .withWorkingDir(session.directories().workingDirectory().map(String::valueOf).orElse(null))
                .withDirChoice(setup.dirChoice())
                .withMessageField(messageField(session))
                .withVoice(setup.voicePath());
        return UiPatch.Operation.replace(form.id(), form.render());
    }

    public ChatMessageField messageField(ManagedSession session) {
        return new ChatMessageField(setup.runtime().management().openExistingSession(session.id())
                .map(setup.commandCatalog()::offeredFor).orElse(List.of()));
    }

    public UiPatch attachDialog(ManagedSessionHandle session, String kind) {
        SessionId sessionId = session.sessionId();
        boolean imagesOnly = ChatAttachmentsComponent.ATTACH_IMAGES.equals(kind);
        var listed = imagesOnly ? ChatAttachmentsComponent.Kind.IMAGES : ChatAttachmentsComponent.Kind.DOCUMENTS;
        var body = UiStack.of("chat-attach-body");
        body.gap(12);
        ManagedSession attachedTo = session.getManagedSession();
        body.child(ChatAttachmentsComponent.node(sessionId, listed, attachedTo.attachments(),
                attachmentService.getIndexedChunks(sessionId)));
        boolean agentIndexesUploads = attachedTo.agentId().flatMap(agentManagement::findAgentById)
                .map(agent -> SessionAttachmentService.Indexing.ofAgent(agent.definition().metadata()))
                .orElse(SessionAttachmentService.Indexing.NONE) == SessionAttachmentService.Indexing.SEARCH_INDEX;
        body.child(ChatAttachmentsComponent.attachZone(sessionId, imagesOnly, agentIndexesUploads));
        return DialogPatch.open(ChatShellComponent.DIALOG_ID, imagesOnly ? "Add images" : "Attached files", body);
    }
}
