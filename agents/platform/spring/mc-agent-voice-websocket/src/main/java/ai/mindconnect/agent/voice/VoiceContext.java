package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.AgentVoiceSetting;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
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
 * @param runtime       where a new conversation's session is opened on its agent, in the scope of the calling thread
 * @param sessionAccess where a conversation's session is checked and opened as a handle for the caller
 */
public record VoiceContext(PluginRegistry registry,
                           ManagementRuntime runtime,
                           SessionAccess sessionAccess,
                           TurnFrameStream frameStream,
                           LlmTranscriptionGateway transcription,
                           LlmSpeechGateway speech,
                           LlmConfigRepository llmConfigRepository,
                           ScopeSupplier scope,
                           VoiceConfig config) {

    /**
     * How the session's agent talks, as the session holds the agent now: the configs it transcribes and
     * speaks with, each one the agent names and that exists, else the server's default, and its greeting
     * ({@link AgentVoiceSetting}). Asked again for every turn, since the session may be switched to another
     * agent while the conversation is open. In the conversation's scope.
     */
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
