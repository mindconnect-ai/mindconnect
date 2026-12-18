package ai.mindconnect.llm.builder;

import ai.mindconnect.llm.model.domain.LlmModelProviderId;
import ai.mindconnect.llm.model.port.out.LlmChatModel;
import ai.mindconnect.llm.model.port.out.LlmEmbeddingModel;
import ai.mindconnect.llm.model.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.port.out.LlmSpeechModel;
import ai.mindconnect.llm.model.port.out.LlmTranscriptionModel;

import java.util.Map;

/**
 * The models given to the builder as the one bundle the gateway takes: each provider's chat, embedding,
 * transcription and speech model. It closes nothing: the bundles the models came from are the gateway bundle's to
 * close, which reports a failing one where the plugin registry would only log it.
 */
record GivenModelBundle(Map<LlmModelProviderId, LlmChatModel> chatModels,
                        Map<LlmModelProviderId, LlmEmbeddingModel> embeddingModels,
                        Map<LlmModelProviderId, LlmTranscriptionModel> transcriptionModels,
                        Map<LlmModelProviderId, LlmSpeechModel> speechModels)
        implements LlmModelBundle {

    GivenModelBundle {
        chatModels = Map.copyOf(chatModels);
        embeddingModels = Map.copyOf(embeddingModels);
        transcriptionModels = Map.copyOf(transcriptionModels);
        speechModels = Map.copyOf(speechModels);
    }
}
