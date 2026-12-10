package ai.mindconnect.llm.builder;

import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import ai.mindconnect.llm.model.port.out.LlmEmbeddingModel;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.port.out.LlmTranscriptionModel;

import java.util.Map;
import java.util.Optional;

/**
 * The models given to the builder as the one bundle the gateway takes: each provider's chat model, the
 * embedding and the transcription model. It closes nothing: the bundles the models came from are the
 * gateway bundle's to close, which reports a failing one where the plugin registry would only log it.
 */
record GivenModelBundle(Map<LlmModelProviderId, LlmChatModel> chatModel, LlmEmbeddingModel embeddingModel,
                        LlmTranscriptionModel transcriptionModel) implements LlmModelBundle {

    GivenModelBundle {
        chatModel = Map.copyOf(chatModel);
    }

    @Override
    public Optional<LlmEmbeddingModel> embedding() {
        return Optional.ofNullable(embeddingModel);
    }

    @Override
    public Optional<LlmTranscriptionModel> transcription() {
        return Optional.ofNullable(transcriptionModel);
    }
}
