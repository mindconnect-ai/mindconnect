package ai.mindconnect.agent.starter.session;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import ai.mindconnect.llm.model.port.out.LlmEmbeddingModel;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.port.out.LlmSpeechModel;
import ai.mindconnect.llm.model.port.out.LlmTranscriptionModel;

/**
 * Our models together with the model bundles the application declares as beans, as the one bundle the
 * gateway takes: a provider of the application's own is served beside ours, and a later bundle wins for
 * a provider an earlier one also serves, as in {@code LlmGatewayBuilder.modelBundle}. Embeddings,
 * transcription and speech come from the first bundle that has them. Only ours is closed here: the application's
 * own are beans, and the context closes them.
 */
record ApplicationModelBundle(LlmModelBundle standard, List<LlmModelBundle> ownBundles) implements LlmModelBundle {

    @Override
    public Map<LlmModelProviderId, LlmChatModel> chatModel() {
        Map<LlmModelProviderId, LlmChatModel> byProvider = new HashMap<>(standard.chatModel());
        ownBundles.forEach(bundle -> byProvider.putAll(bundle.chatModel()));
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
        standard.close();
    }

    private Stream<LlmModelBundle> all() {
        return Stream.concat(Stream.of(standard), ownBundles.stream());
    }
}
