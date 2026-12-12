package ai.mindconnect.agent.voice;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.api.service.SessionStarter;
import ai.mindconnect.agent.api.service.SessionTurnService;
import ai.mindconnect.agent.api.rest.service.TurnFrameStream;
import ai.mindconnect.llm.gateway.port.in.LlmSpeechGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.PluginRegistry;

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
}
