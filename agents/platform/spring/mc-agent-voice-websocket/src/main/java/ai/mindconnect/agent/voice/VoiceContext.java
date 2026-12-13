package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.AgentSpeechConfig;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.api.service.SessionStarter;
import ai.mindconnect.agent.api.service.SessionTurnService;
import ai.mindconnect.agent.api.rest.service.TurnFrameStream;
import ai.mindconnect.llm.gateway.port.in.LlmSpeechGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.PluginRegistry;

import java.util.Optional;

/**
 * Everything a voice conversation reaches out to, handed over as one so a
 * conversation per connection stays cheap to create. Sessions are opened,
 * checked and driven through the same services the REST chat endpoint uses, so
 * the access policy and the runtime's turn handling are the same for both.
 *
 * @param registry where the turn service is found, in the scope of the calling thread
 */
public record VoiceContext(PluginRegistry registry,
                           SessionStarter sessionStarter,
                           SessionAccess sessionAccess,
                           SessionTurnService sessionTurnService,
                           TurnFrameStream frameStream,
                           LlmTranscriptionGateway transcription,
                           LlmSpeechGateway speech,
                           LlmConfigRepository llmConfigRepository,
                           ScopeSupplier scope,
                           VoiceConfig config) {

    /**
     * The configs the session's agent transcribes and speaks with, as the session holds the agent now: each
     * one the agent names and that exists, else the server's default ({@link AgentSpeechConfig}). Asked
     * again for every turn, since the session may be switched to another agent while the conversation is
     * open. In the conversation's scope.
     */
    AgentSpeechConfig speechConfig(SessionId sessionId) {
        Optional<AgentDefinition> agent = registry.find(SessionManagement.class)
                .flatMap(sessions -> sessions.findSession(sessionId))
                .flatMap(ManagedSession::agent)
                .map(SessionAgent::definition);
        AgentSpeechConfig named = agent.map(definition -> AgentSpeechConfig.ofAgent(definition.metadata()))
                .orElseGet(AgentSpeechConfig::of);
        String agentName = agent.map(AgentDefinition::name).orElse(null);
        return new AgentSpeechConfig(
                named.speechToTextOr(config.speechToTextConfig(), agentName, llmConfigRepository::findResolvedByName),
                named.textToSpeechOr(config.textToSpeechConfig(), agentName, llmConfigRepository::findResolvedByName));
    }
}
