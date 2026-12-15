package ai.mindconnect.agent.starter.session;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
 * a provider an earlier one also serves, as in {@code LlmGatewayBuilder.modelBundle}. Embeddings,
 * transcription and speech come from the first bundle that has them; a transcription or speech model of a
 * single provider, such as AssemblyAI's, from the last bundle that names the provider. The contributed ones are
 * asked each time, so a plugin installed after the gateway still serves its chat model. Only ours are closed here:
 * the application's own are its plugins' to close.
 *
 * @param ourBundles the standard models first, then the ones of a single provider
 */
record ApplicationModelBundle(List<LlmModelBundle> ourBundles, Supplier<List<LlmModelBundle>> ownBundles) implements LlmModelBundle {

    @Override
    public Map<LlmModelProviderId, LlmChatModel> chatModel() {
        Map<LlmModelProviderId, LlmChatModel> byProvider = new HashMap<>();
        all().forEach(bundle -> byProvider.putAll(bundle.chatModel()));
        return Map.copyOf(byProvider);
    }

    @Override
    public Map<LlmModelProviderId, LlmTranscriptionModel> transcriptionModelByProvider() {
        Map<LlmModelProviderId, LlmTranscriptionModel> byProvider = new LinkedHashMap<>();
        all().forEach(bundle -> byProvider.putAll(bundle.transcriptionModelByProvider()));
        return Map.copyOf(byProvider);
    }

    @Override
    public Map<LlmModelProviderId, LlmSpeechModel> speechModelByProvider() {
        Map<LlmModelProviderId, LlmSpeechModel> byProvider = new LinkedHashMap<>();
        all().forEach(bundle -> byProvider.putAll(bundle.speechModelByProvider()));
        return Map.copyOf(byProvider);
    }

    @Override
    public Optional<LlmEmbeddingModel> embedding() {
        return all().flatMap(bundle -> bundle.embedding().stream()).findFirst();
    }

    @Override
    public Optional<LlmTranscriptionModel> transcription() {
        return all().flatMap(bundle -> bundle.transcription().stream()).findFirst();
    }

    @Override
    public Optional<LlmSpeechModel> speech() {
        return all().flatMap(bundle -> bundle.speech().stream()).findFirst();
    }

    @Override
    public void close() {
        new CloseableGroup("our model bundles", ourBundles).close();
    }

    private Stream<LlmModelBundle> all() {
        return Stream.concat(ourBundles.stream(), ownBundles.get().stream());
    }
}
