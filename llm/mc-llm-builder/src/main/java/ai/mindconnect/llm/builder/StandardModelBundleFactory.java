package ai.mindconnect.llm.builder;

import ai.mindconnect.llm.model.api.port.out.LlmModelBundle;
import ai.mindconnect.llm.model.standard.bundle.LlmStandardModelBundle;

/**
 * Our models, in a class of their own so that the builder touches {@code mc-llm-model-standard}
 * only when it calls here, after asking whether the module is there.
 */
final class StandardModelBundleFactory {

    private StandardModelBundleFactory() {
    }

    static LlmModelBundle create() {
        return LlmStandardModelBundle.create();
    }
}
