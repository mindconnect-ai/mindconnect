package ai.mindconnect.agent.starter.voice;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.voice.VoiceConfig;
import ai.mindconnect.agent.voice.VoiceContext;
import ai.mindconnect.agent.voice.websocket.VoiceHandshakeHandler;
import ai.mindconnect.agent.voice.websocket.VoiceHandshakeInterceptor;
import ai.mindconnect.agent.voice.websocket.VoiceWebSocketHandler;
import ai.mindconnect.agent.api.service.auth.CurrentCaller;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.api.service.SessionStarter;
import ai.mindconnect.agent.api.service.SessionTurnService;
import ai.mindconnect.agent.api.rest.service.TurnFrameStream;
import ai.mindconnect.agent.api.rest.voice.BrowserVoiceEndpoint;
import ai.mindconnect.llm.gateway.port.in.LlmSpeechGateway;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.support.OriginHandshakeInterceptor;
import org.springframework.web.socket.server.support.WebSocketHandlerMapping;
import org.springframework.web.socket.server.support.WebSocketHttpRequestHandler;

import java.util.List;
import java.util.Map;

/**
 * Registers the voice endpoint on a server that has the agent runtime and the
 * REST API. Adding the module is all a host does: the endpoint
 * ({@code mindconnect.voice.path}, default {@code /api/voice}) sits under the
 * API's security and scope binding, so a client authenticates its handshake
 * like any API call and names the namespace with {@code X-Mindconnect-Namespace}.
 *
 * <p>The same handler is served a second time for the server's own pages
 * ({@code mindconnect.voice.browser-path}, default {@code /chat/voice}): a
 * browser cannot put a bearer token on a WebSocket, so there the handshake rides
 * the login session like every other request of the UI, in the namespace the
 * user selected. That path is same-origin only, whatever
 * {@code mindconnect.voice.allowed-origins} says: a cookie travels with a
 * cross-site handshake, and only the origin check keeps a foreign page from
 * talking as the signed-in user.
 */
@AutoConfiguration
@EnableWebSocket
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "mindconnect.voice", name = "enabled", matchIfMissing = true)
public class VoiceWebSocketAutoConfiguration implements WebSocketConfigurer {

    private static final String BROWSER_PATH_SET = "!'${mindconnect.voice.browser-path:/chat/voice}'.isBlank()";

    @Value("${mindconnect.voice.path:/api/voice}")
    private String path;

    @Value("${mindconnect.voice.browser-path:/chat/voice}")
    private String browserPath;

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
                                       @Value("${mindconnect.voice.language:de}") String language,
                                       @Value("${mindconnect.voice.min-confidence:" + VoiceConfig.MIN_CONFIDENCE
                                               + "}") double minConfidence) {
        return new VoiceConfig(stt, tts, language, maxUtteranceBytes, minConfidence);
    }

    @Bean
    public VoiceContext voiceContext(PluginRegistry registry, SessionStarter sessionStarter, SessionAccess sessionAccess,
                                     SessionTurnService sessionTurnService, TurnFrameStream frameStream,
                                     LlmTranscriptionGateway transcription, LlmSpeechGateway speech,
                                     LlmConfigRepository llmConfigRepository, ScopeSupplier scope, VoiceConfig config) {
        return new VoiceContext(registry, sessionStarter, sessionAccess, sessionTurnService, frameStream, transcription, speech,
                llmConfigRepository, scope, config);
    }

    @Bean
    public VoiceWebSocketHandler voiceWebSocketHandler(VoiceContext context, ObjectMapper json) {
        return new VoiceWebSocketHandler(context, json);
    }

    @Bean
    public VoiceHandshakeInterceptor voiceHandshakeInterceptor(CurrentCaller currentCaller, ScopeSupplier scope) {
        return new VoiceHandshakeInterceptor(currentCaller, scope);
    }

    /** Tells a page that it may offer a voice conversation, and where it opens one. */
    @Bean
    @ConditionalOnExpression(BROWSER_PATH_SET)
    public BrowserVoiceEndpoint browserVoiceEndpoint() {
        return new BrowserVoiceEndpoint(browserPath);
    }

    /**
     * The browser's path, mapped on its own and ahead of the controllers: a UI's catch-all route (a single
     * page app's {@code /chat/**}) would otherwise take the handshake. Only a WebSocket upgrade is taken
     * here; any other request on the path goes on to the rest of the application.
     *
     * <p>The origin check has no allowed origins on purpose: only a handshake from the server's own origin
     * (or one without an {@code Origin} header, which no browser omits) gets through.
     */
    @Bean
    @ConditionalOnExpression(BROWSER_PATH_SET)
    public WebSocketHandlerMapping browserVoiceHandlerMapping() {
        var handshake = new WebSocketHttpRequestHandler(handler.getObject(), new VoiceHandshakeHandler());
        handshake.setHandshakeInterceptors(List.of(interceptor.getObject(), new OriginHandshakeInterceptor()));
        var mapping = new WebSocketHandlerMapping();
        mapping.setUrlMap(Map.of(browserPath, handshake));
        mapping.setWebSocketUpgradeMatch(true);
        mapping.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return mapping;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        var registration = registry.addHandler(handler.getObject(), path)
                .setHandshakeHandler(new VoiceHandshakeHandler()).addInterceptors(interceptor.getObject());
        if (allowedOrigins.length > 0) registration.setAllowedOriginPatterns(allowedOrigins);
    }
}
