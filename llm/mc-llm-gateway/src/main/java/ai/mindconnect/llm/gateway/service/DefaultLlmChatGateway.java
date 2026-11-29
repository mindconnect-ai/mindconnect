package ai.mindconnect.llm.gateway.service;

import ai.mindconnect.llm.management.api.port.out.SecretResolver;
import ai.mindconnect.llm.model.api.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.api.port.out.LlmChatModel;
import ai.mindconnect.llm.gateway.api.domain.UnknownLlmConfigException;
import ai.mindconnect.llm.model.api.domain.Cancellation;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.gateway.api.domain.LlmChatGatewayRequest;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.api.domain.LlmTransientException;
import ai.mindconnect.llm.model.api.port.out.LlmCallListener;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Routes a chat request at the config it names, following aliases, and streams
 * through the provider's chat model. It is where routing knowledge lives: the
 * config's defaults and the request's overrides are merged here into the model's
 * request, the secrets resolved into its endpoint, and the config's retry policy and
 * rate limit applied around the model, which sees none of it. When the provider
 * answers with a transient error after the config's own retries and the config names
 * {@link LlmConfig#fallbackModels() fallback models}, the request is re-routed at
 * the next name until one answers. A fallback is taken only while nothing has
 * streamed, since switching mid-answer would duplicate what the caller saw;
 * chat models report 429 and 529 before any content, so that is the normal case.
 */
public class DefaultLlmChatGateway implements LlmChatGateway {

    private static final Logger log = LoggerFactory.getLogger(DefaultLlmChatGateway.class);

    private final LlmConfigRepository configRepository;
    private final LlmChatModelCall call;
    private final SecretResolver secrets;

    /** @param chatModelByProvider the chat model of each provider, by the id a config names its provider with */
    public DefaultLlmChatGateway(LlmConfigRepository configRepository,
                                 Map<LlmModelProviderId, LlmChatModel> chatModelByProvider, SecretResolver secrets) {
        this.configRepository = configRepository;
        // Throttling outside Retrying, so one rate-limit permit covers a whole
        // call including its 429/529 retries.
        this.call = new ThrottlingLlmChatModel(new RetryingLlmChatModel(new LlmChatModelSelector(chatModelByProvider)));
        this.secrets = secrets;
    }

    @Override
    public void chatStreaming(LlmChatGatewayRequest request,
                              Consumer<LlmChatStreamChunk> handler,
                              Cancellation cancellation,
                              LlmCallListener listener) {
        LlmConfig config = resolveConfig(request);
        List<LlmConfig> chain = fallbackChain(config);
        if (chain.size() == 1) {
            // The common case: no fallbacks — route straight through, nothing to guard.
            try {
                send(config, request, handler, cancellation, listener, request.configName());
            } catch (LlmTransientException te) {
                if (!cancellation.isCancelled() && (config.retry() == null || !config.retry().enabled())) {
                    // The case worth seeing by itself: nothing was configured to absorb it, and an admin can fix that.
                    log.warn("LLM transient error HTTP {} on config '{}' (model {}) — retry is off and no fallback "
                            + "models are configured; the call fails", te.status(), config.name(), config.model());
                }
                throw te;
            }
            return;
        }

        for (int i = 0; i < chain.size(); i++) {
            LlmConfig attempt = chain.get(i);
            // Latch: flips the first time a chunk reaches the caller. From then
            // on the answer is this config's, and no fallback may replace it.
            AtomicBoolean committed = new AtomicBoolean(false);
            Consumer<LlmChatStreamChunk> guarded = chunk -> {
                committed.set(true);
                handler.accept(chunk);
            };
            try {
                send(attempt, request, guarded, cancellation, listener, i == 0 ? request.configName() : attempt.name());
                if (i > 0) {
                    log.info("LLM fallback succeeded: config '{}' (model {}) answered for rate-limited '{}'",
                            attempt.name(), attempt.model(), config.name());
                }
                return;
            } catch (LlmTransientException te) {
                boolean last = i == chain.size() - 1;
                if (committed.get() || cancellation.isCancelled() || last) {
                    if (last && !committed.get()) {
                        log.error("LLM rate limit HTTP {}: config '{}' and all {} fallback(s) {} are exhausted — "
                                        + "giving up",
                                te.status(), config.name(), chain.size() - 1, names(chain.subList(1, chain.size())));
                    }
                    throw te;
                }
                LlmConfig next = chain.get(i + 1);
                log.warn("LLM rate limit HTTP {} on config '{}' (model {}) — falling back to '{}' (model {}), "
                                + "fallback {} of {}",
                        te.status(), attempt.name(), attempt.model(), next.name(), next.model(),
                        i + 1, chain.size() - 1);
            }
        }
    }

    /**
     * One attempt at one config: secrets resolved into the endpoint, defaults and overrides merged
     * into the model's request, and the call's report named after the config it was routed by —
     * the alias the caller named for the primary, the fallback's own name for a fallback.
     */
    private void send(LlmConfig config, LlmChatGatewayRequest request, Consumer<LlmChatStreamChunk> handler,
                      Cancellation cancellation, LlmCallListener listener, String routedName) {
        LlmConfig resolved = secrets.resolve(config);
        call.chatStreaming(resolved, LlmModelRequestMapper.endpoint(resolved),
                LlmModelRequestMapper.chatRequest(resolved, request), handler, cancellation,
                event -> listener.onCall(event.withLlmConfigName(routedName)));
    }

    private LlmConfig resolveConfig(LlmChatGatewayRequest request) {
        // Aliases point at another config by name — findResolvedByName follows the chain.
        return configRepository.findResolvedByName(request.configName())
                .orElseThrow(() -> new UnknownLlmConfigException(request.configName()));
    }

    /**
     * The configs to try, in order: the resolved primary followed by each of
     * its {@link LlmConfig#fallbackModels()} that resolves to a config of its
     * own. A name nothing carries is skipped with a warning rather than failing
     * the call — a typo in a fallback list must not take down a working model.
     * The primary itself and repeated names are dropped, so a list that circles
     * back cannot make the same call twice.
     */
    private List<LlmConfig> fallbackChain(LlmConfig primary) {
        List<LlmConfig> chain = new ArrayList<>();
        chain.add(primary);
        if (!primary.hasFallbackModels()) return chain;
        Set<String> seen = new LinkedHashSet<>();
        seen.add(primary.name());
        for (String name : primary.fallbackModels()) {
            LlmConfig resolved;
            try {
                resolved = configRepository.findResolvedByName(name).orElse(null);
            } catch (RuntimeException e) {
                // A broken or circular alias chain behind the name.
                log.warn("LLM fallback '{}' of config '{}' cannot be resolved: {}",
                        name, primary.name(), e.getMessage());
                continue;
            }
            if (resolved == null) {
                log.warn("LLM fallback '{}' of config '{}' names no known config — skipping it",
                        name, primary.name());
                continue;
            }
            if (seen.add(resolved.name())) chain.add(resolved);
        }
        return chain;
    }

    private static String names(List<LlmConfig> configs) {
        return configs.stream().map(LlmConfig::name).collect(Collectors.joining(", ", "[", "]"));
    }
}
