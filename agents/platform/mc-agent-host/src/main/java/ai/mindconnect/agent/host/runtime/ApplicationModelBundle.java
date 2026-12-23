package ai.mindconnect.agent.host.runtime;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

import ai.mindconnect.common.assembly.CloseableGroup;
import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import ai.mindconnect.llm.model.port.out.LlmEmbeddingModel;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.port.out.LlmSpeechModel;
import ai.mindconnect.llm.model.port.out.LlmTranscriptionModel;

/**
 * Our models together with the model bundles the application's plugins contribute, as the one bundle the
 * gateway takes: a provider of the application's own is served beside ours, and a later bundle wins for
 * a provider an earlier one also serves, as in {@code LlmGatewayBuilder.modelBundle}, for each kind of model
 * alike. The contributed ones are
 * asked each time, so a plugin installed after the gateway still serves its chat model. Only ours are closed here:
 * the application's own are its plugins' to close.
 *
 * @param ourBundles the standard models first, then the ones of a single provider
 */
public record ApplicationModelBundle(List<LlmModelBundle> ourBundles, Supplier<List<LlmModelBundle>> ownBundles) implements LlmModelBundle {

    @Override
    public Map<LlmModelProviderId, LlmChatModel> chatModels() {
        return merged(LlmModelBundle::chatModels);
    }

    @Override
    public Map<LlmModelProviderId, LlmEmbeddingModel> embeddingModels() {
        return merged(LlmModelBundle::embeddingModels);
    }

    @Override
    public Map<LlmModelProviderId, LlmTranscriptionModel> transcriptionModels() {
        return merged(LlmModelBundle::transcriptionModels);
    }

    @Override
    public Map<LlmModelProviderId, LlmSpeechModel> speechModels() {
        return merged(LlmModelBundle::speechModels);
    }

    /** One kind of model of every bundle, a later bundle winning for a provider an earlier one also serves. */
    private <M> Map<LlmModelProviderId, M> merged(Function<LlmModelBundle, Map<LlmModelProviderId, M>> kind) {
        Map<LlmModelProviderId, M> byProvider = new LinkedHashMap<>();
        all().forEach(bundle -> byProvider.putAll(kind.apply(bundle)));
        return Map.copyOf(byProvider);
    }

    @Override
    public void close() {
        new CloseableGroup("our model bundles", ourBundles).close();
    }

    private Stream<LlmModelBundle> all() {
        return Stream.concat(ourBundles.stream(), ownBundles.get().stream());
    }
}
