package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.plugin.llm.AgentVoiceSetting;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.api.rest.controller.TurnFrameStream;
import ai.mindconnect.llm.gateway.port.in.LlmSpeechGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.PluginRegistry;

import java.util.Optional;

/**
 * Everything a voice conversation reaches out to, handed over as one so a
 * conversation per connection stays cheap to create. Sessions are opened and
 * checked as the REST chat endpoint opens and checks them, and driven through
 * the session's handle as it drives them, so the access policy and the
 * runtime's turn handling are the same for both.
 *
 * @param registry      where the session's agent and voice settings are found, in the scope of the calling thread
 * @param runtime       where a conversation's session is opened, checked and driven, in the scope of the calling thread
 */
public record VoiceContext(PluginRegistry registry,
                           ManagementRuntime runtime,
                           TurnFrameStream frameStream,
                           LlmTranscriptionGateway transcription,
                           LlmSpeechGateway speech,
                           LlmConfigRepository llmConfigRepository,
                           ScopeSupplier scope,
                           VoiceConfig config) {

    ManagedSessionHandle openForTalking(SessionId sessionId, UserId user) {
        ManagedSession session = runtime.sessionManagement().findSession(sessionId)
                .filter(found -> user != null && runtime.accessGuard().allows(user, AccessAction.READ, resource(found)))
                .orElseThrow(RequestRefusedException::noSuchSession);
        if (!runtime.accessGuard().allows(user, AccessAction.WRITE, resource(session))) {
            throw new RequestRefusedException(RequestRefusedException.Reason.FORBIDDEN, "You may not write this session");
        }
        return runtime.openExistingSession(sessionId).orElseThrow(RequestRefusedException::noSuchSession);
    }

    private static AccessResource.Session resource(ManagedSession session) {
        return AccessResource.Session.of(session.id(), session.userId());
    }

    AgentVoiceSetting voiceSetting(SessionId sessionId) {
        Optional<AgentDefinition> agent = registry.find(SessionManagement.class)
                .flatMap(sessions -> sessions.findSession(sessionId))
                .flatMap(ManagedSession::agent)
                .map(SessionAgent::definition);
        AgentVoiceSetting named = agent.map(definition -> AgentVoiceSetting.ofAgent(definition.metadata()))
                .orElseGet(AgentVoiceSetting::of);
        String agentName = agent.map(AgentDefinition::name).orElse(null);
        return new AgentVoiceSetting(
                named.speechToTextOr(config.speechToTextConfig(), agentName, llmConfigRepository::findResolvedByName),
                named.textToSpeechOr(config.textToSpeechConfig(), agentName, llmConfigRepository::findResolvedByName),
                named.greeting());
    }
}
