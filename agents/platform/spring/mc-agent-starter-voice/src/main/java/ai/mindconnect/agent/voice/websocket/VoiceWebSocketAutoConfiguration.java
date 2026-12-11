package ai.mindconnect.agent.voice.websocket;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.voice.VoiceConfig;
import ai.mindconnect.agent.voice.VoiceContext;
import ai.mindconnect.agentrest.auth.CurrentUsers;
import ai.mindconnect.agentrest.auth.SessionAccess;
import ai.mindconnect.agentrest.service.ChatOpening;
import ai.mindconnect.agentrest.service.SessionTurns;
import ai.mindconnect.agentrest.service.TurnFrameStream;
import ai.mindconnect.llm.gateway.port.in.LlmSpeechGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * Registers the voice endpoint on a server that has the agent runtime and the
 * REST API. Adding the module is all a host does: the endpoint
 * ({@code mindconnect.voice.path}, default {@code /api/voice}) sits under the
 * API's security and scope binding, so a client authenticates its handshake
 * like any API call and names the namespace with {@code X-Mindconnect-Namespace}.
 */
@AutoConfiguration
@EnableWebSocket
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "mindconnect.voice", name = "enabled", matchIfMissing = true)
public class VoiceWebSocketAutoConfiguration implements WebSocketConfigurer {

    @Value("${mindconnect.voice.path:/api/voice}")
    private String path;

    @Value("${mindconnect.voice.allowed-origins:}")
    private String[] allowedOrigins;

    @Value("${mindconnect.voice.max-utterance-bytes:10485760}")
    private int maxUtteranceBytes;

    private final ObjectProvider<VoiceWebSocketHandler> handler;
    private final ObjectProvider<VoiceHandshakeInterceptor> interceptor;

    public VoiceWebSocketAutoConfiguration(ObjectProvider<VoiceWebSocketHandler> handler,
                                           ObjectProvider<VoiceHandshakeInterceptor> interceptor) {
        this.handler = handler;
        this.interceptor = interceptor;
    }

    @Bean
    public VoiceConfig voiceConfig(@Value("${mindconnect.voice.speech-to-text:speech-to-text}") String stt,
                                       @Value("${mindconnect.voice.text-to-speech:text-to-speech}") String tts,
                                       @Value("${mindconnect.voice.language:de}") String language) {
        return new VoiceConfig(stt, tts, language, maxUtteranceBytes);
    }

    @Bean
    public VoiceContext voiceContext(PluginRegistry registry, ChatOpening chatOpening, SessionAccess sessionAccess,
                                     SessionTurns sessionTurns, TurnFrameStream frameStream,
                                     LlmTranscriptionGateway transcription, LlmSpeechGateway speech,
                                     LlmConfigRepository llmConfigRepository, ScopeSupplier scope, VoiceConfig config) {
        return new VoiceContext(registry, chatOpening, sessionAccess, sessionTurns, frameStream, transcription, speech,
                llmConfigRepository, scope, config);
    }

    @Bean
    public VoiceWebSocketHandler voiceWebSocketHandler(VoiceContext context, ObjectMapper json) {
        return new VoiceWebSocketHandler(context, json);
    }

    @Bean
    public VoiceHandshakeInterceptor voiceHandshakeInterceptor(CurrentUsers currentUsers, ScopeSupplier scope) {
        return new VoiceHandshakeInterceptor(currentUsers, scope);
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        var registration = registry.addHandler(handler.getObject(), path).addInterceptors(interceptor.getObject());
        if (allowedOrigins.length > 0) registration.setAllowedOriginPatterns(allowedOrigins);
    }
}
