package ai.mindconnect.llm.gateway.service;


import ai.mindconnect.llm.model.api.domain.Cancellation;
import ai.mindconnect.llm.model.api.domain.FinishReason;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.LlmConfigId;
import ai.mindconnect.llm.management.api.domain.LlmModelProvider;
import ai.mindconnect.llm.model.api.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.api.domain.LlmCallEvent;
import ai.mindconnect.llm.model.api.domain.LlmMessage;
import ai.mindconnect.llm.gateway.api.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.api.domain.LlmTransientException;
import ai.mindconnect.llm.model.api.port.out.LlmCallListener;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import ai.mindconnect.llm.model.api.port.out.LlmChatModel;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The rate-limit fallback chain: a config that names fallback models is
 * re-routed at the next one when its provider answers 429/529.
 */
class DefaultLlmChatGatewayFallbackTest {

    private final Map<LlmConfigId, LlmConfig> store = new ConcurrentHashMap<>();
    /** Each config has a provider of its own, named like it, so the stub behind a config is found by its provider. */
    private final Map<LlmModelProviderId, LlmChatModel> chatModelByProvider = new HashMap<>();
    /** Config names a model was called for, in order. */
    private final List<String> routedTo = new ArrayList<>();

    private LlmConfigRepository repository() {
        return new LlmConfigRepository() {
            @Override public void save(LlmConfig c) { store.put(c.id(), c); }
            @Override public Optional<LlmConfig> findById(LlmConfigId id) { return Optional.ofNullable(store.get(id)); }
            @Override public Optional<LlmConfig> findByName(String name) {
                return store.values().stream().filter(c -> c.name().equals(name)).findFirst();
            }
            @Override public List<LlmConfig> findAll() { return List.copyOf(store.values()); }
            @Override public void deleteById(LlmConfigId id) { store.remove(id); }
        };
    }

    /** The gateway over the configs and stubs registered so far. */
    private DefaultLlmChatGateway service() {
        return new DefaultLlmChatGateway(repository(), chatModelByProvider, config -> config);
    }

    /** A config that names its fallbacks, plus a stub chat model behind it. */
    private LlmConfig config(String name, LlmChatModel chatModel, String... fallbacks) {
        LlmConfig config = new LlmConfig(LlmConfigId.random(), name, LlmModelProvider.of(name), name + "-model",
                "http://localhost:1234", "key", 0.7, 2048, Map.of(), null, false, null, null, null, null, null)
                .withFallbackModels(List.of(fallbacks));
        store.put(config.id(), config);
        chatModelByProvider.put(new LlmModelProviderId(name), (endpoint, request, handler, cancellation, listener) -> {
            routedTo.add(name);
            chatModel.chatStreaming(endpoint, request, handler, cancellation, listener);
        });
        return config;
    }

    /** Answers with two chunks and a Done. */
    private static LlmChatModel answering(String text) {
        return (endpoint, request, handler, cancellation, listener) -> {
            handler.accept(new LlmChatStreamChunk.TextDelta(text));
            handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
        };
    }

    /** Rejects with a rate limit before streaming anything, as a real chat model does. */
    private static LlmChatModel rateLimited() {
        return (endpoint, request, handler, cancellation, listener) -> {
            throw new LlmTransientException(429, 0, "rate limited: " + request.model());
        };
    }

    private String chat(String configName) {
        StringBuilder text = new StringBuilder();
        service().chatStreaming(LlmChatGatewayRequest.of(configName, List.of(LlmMessage.user("Hi"))),
                chunk -> {
                    if (chunk instanceof LlmChatStreamChunk.TextDelta td) text.append(td.text());
                },
                Cancellation.none(), LlmCallListener.NOOP);
        return text.toString();
    }

    @Test
    void aRateLimitedConfigFallsBackToTheNextNamedModel() {
        config("primary", rateLimited(), "backup");
        config("backup", answering("from backup"));

        assertThat(chat("primary")).isEqualTo("from backup");
        assertThat(routedTo).containsExactly("primary", "backup");
    }

    @Test
    void theFallbackCallIsReportedUnderTheFallbackConfigName() {
        List<String> seen = new ArrayList<>();
        config("primary", rateLimited(), "backup");
        config("backup", (endpoint, request, handler, cancellation, listener) -> {
            listener.onCall(new LlmCallEvent(java.time.Instant.now(), 0, null, request.model(), 1, 1, 0, 0, "STOP",
                    "{}", List.of(), null, null, null));
            handler.accept(new LlmChatStreamChunk.Done(FinishReason.STOP, 1, 1, 0, 0));
        });

        service().chatStreaming(LlmChatGatewayRequest.of("primary", List.of(LlmMessage.user("Hi"))), chunk -> { },
                Cancellation.none(), event -> seen.add(event.llmConfigName()));

        assertThat(seen).containsExactly("backup");
    }

    @Test
    void fallbacksAreTriedInOrderUntilOneAnswers() {
        config("primary", rateLimited(), "second", "third");
        config("second", rateLimited());
        config("third", answering("third answered"));

        assertThat(chat("primary")).isEqualTo("third answered");
        assertThat(routedTo).containsExactly("primary", "second", "third");
    }

    @Test
    void theRateLimitPropagatesWhenEveryFallbackIsLimitedToo() {
        config("primary", rateLimited(), "backup");
        config("backup", rateLimited());

        assertThatThrownBy(() -> chat("primary"))
                .isInstanceOf(LlmTransientException.class)
                .hasMessageContaining("backup");
        assertThat(routedTo).containsExactly("primary", "backup");
    }

    @Test
    void nothingFallsBackOnceTheAnswerHasStartedStreaming() {
        // A 429 in the middle of a stream cannot be retried on another model:
        // the caller already saw half an answer.
        config("primary", (endpoint, request, handler, cancellation, listener) -> {
            handler.accept(new LlmChatStreamChunk.TextDelta("half an answer"));
            throw new LlmTransientException(429, 0, "limited mid-stream");
        }, "backup");
        config("backup", answering("backup"));

        assertThatThrownBy(() -> chat("primary")).isInstanceOf(LlmTransientException.class);
        assertThat(routedTo).containsExactly("primary");
    }

    @Test
    void aNonTransientFailureDoesNotFallBack() {
        config("primary", (endpoint, request, handler, cancellation, listener) -> {
            throw new IllegalStateException("bad request");
        }, "backup");
        config("backup", answering("backup"));

        assertThatThrownBy(() -> chat("primary")).isInstanceOf(IllegalStateException.class);
        assertThat(routedTo).containsExactly("primary");
    }

    @Test
    void aFallbackNamingNoKnownConfigIsSkipped() {
        config("primary", rateLimited(), "typo", "backup");
        config("backup", answering("backup answered"));

        assertThat(chat("primary")).isEqualTo("backup answered");
        assertThat(routedTo).containsExactly("primary", "backup");
    }

    @Test
    void aFallbackMayNameAnAliasAndIsResolvedThroughIt() {
        config("primary", rateLimited(), "cloud");
        config("real-cloud", answering("cloud answered"));
        LlmConfig alias = LlmConfig.alias("cloud", "real-cloud");
        store.put(alias.id(), alias);

        assertThat(chat("primary")).isEqualTo("cloud answered");
        assertThat(routedTo).containsExactly("primary", "real-cloud");
    }

    @Test
    void aFallbackListThatPointsBackAtThePrimaryDoesNotCallItTwice() {
        config("primary", rateLimited(), "primary", "backup");
        config("backup", answering("backup answered"));

        assertThat(chat("primary")).isEqualTo("backup answered");
        assertThat(routedTo).containsExactly("primary", "backup");
    }
}
