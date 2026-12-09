package ai.mindconnect.agent.plugin.jtokkit;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;

import ai.mindconnect.agent.session.port.out.TokenCounter;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Counts tokens with a real tokenizer instead of estimating them from a
 * text's length. One encoding for every model, because the counter is asked
 * with a text and not with a model; for other model families it is a close estimate.
 */
public final class JtokkitTokenizerPlugin implements Plugin {

    @Override
    public String name() {
        return "tokenizer";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(TokenCounter.class, () -> {
            // Built once, on first use: loading an encoding's vocabulary is not cheap.
            Encoding encoding = Encodings.newDefaultEncodingRegistry().getEncoding(EncodingType.O200K_BASE);
            return new TokenCounter() {
                @Override
                public int count(String text) {
                    return text == null || text.isEmpty() ? 0 : encoding.countTokens(text);
                }

                @Override
                public String name() {
                    return "jtokkit:" + encoding.getName();
                }
            };
        });
    }
}
