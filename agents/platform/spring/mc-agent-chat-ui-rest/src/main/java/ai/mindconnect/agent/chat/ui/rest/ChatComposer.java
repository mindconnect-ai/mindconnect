package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.chat.service.ActiveStreams;
import ai.mindconnect.agent.chat.ui.component.ChatAgent;
import ai.mindconnect.agent.chat.ui.component.ChatFormComponent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.model.UiPatch;

/** Chat UI: redraws the composer whole, keeping Stop while a turn runs, after its counts or folder change. */
public final class ChatComposer {

    private final SessionManagement sessionManagement;
    private final AgentManagement agentManagement;
    private final SessionFileService sessionFileService;
    private final ActiveStreams activeStreams;
    private final ChatSetup setup;

    public ChatComposer(SessionManagement sessionManagement, AgentManagement agentManagement,
                        SessionFileService sessionFileService, ActiveStreams activeStreams, ChatSetup setup) {
        this.sessionManagement = sessionManagement;
        this.agentManagement = agentManagement;
        this.sessionFileService = sessionFileService;
        this.activeStreams = activeStreams;
        this.setup = setup;
    }

    public UiPatch.Operation refresh(SessionId sessionId) {
        return refresh(sessionManagement.getSession(sessionId));
    }

    public UiPatch.Operation refresh(ManagedSession session) {
        var agent = ChatAgent.effective(sessionManagement, agentManagement, session);
        boolean streaming = activeStreams.findHandle(SessionOwnership.channelOf(session.id())).isPresent();
        var form = new ChatFormComponent(session.id(), ChatAgent.id(agent), streaming)
                .withModelLabel(setup.modelLabel(ChatAgent.model(agent)))
                .withAttachments(sessionFileService.attachments(session.id()))
                .withAgentCounts(agent, setup.toolOffer().names())
                .withWorkingDir(session.directories().workingDirectory().map(String::valueOf).orElse(null))
                .withDirChoice(setup.dirChoice())
                .withVoice(setup.voicePath());
        return UiPatch.Operation.replace(form.id(), form.render());
    }
}
