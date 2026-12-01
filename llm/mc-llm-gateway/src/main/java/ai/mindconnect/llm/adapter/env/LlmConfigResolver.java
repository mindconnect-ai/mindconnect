package ai.mindconnect.llm.adapter.env;

import ai.mindconnect.common.TestOnly;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.common.util.encryption.EncryptionHelper;
import ai.mindconnect.llm.management.port.out.SecretResolver;
import ai.mindconnect.llm.management.domain.LlmConfig;

/**
 * The harness's {@link SecretResolver}: placeholders from its environment chain,
 * keys decrypted with its encryption key. The static forms serve the places
 * that resolve a config without a gateway call, such as the admin UI's model
 * catalog.
 */
public final class LlmConfigResolver implements SecretResolver {

    private final EnvVarResolver env;
    private final EncryptionHelper encryption;

    /** @param env where {@code ${VAR}} placeholders resolve from: on a server the user's, the namespace's and the process's variables, in that order */
    public LlmConfigResolver(EnvVarResolver env, EncryptionHelper encryption) {
        this.env = env;
        this.encryption = encryption;
    }

    @Override
    public LlmConfig resolve(LlmConfig config) {
        return resolved(config, env, encryption);
    }

    /**
     * A copy with the {@code ${VAR}} placeholders of its string fields expanded from the
     * process environment alone, the library and desktop case. Not at save time, so the
     * raw placeholder is preserved in storage.
     */
    public static LlmConfig resolved(LlmConfig config) {
        return resolved(config, EnvVarResolver.system());
    }

    /**
     * The same, resolved against {@code env}. The {@code apiKey} may come from the user's
     * own variables; {@code name}, {@code model} and {@code baseUrl} resolve from
     * {@link EnvVarResolver#shared()} only, so a user brings their own key, never their own
     * endpoint for a config that may still carry the installation's key.
     */
    public static LlmConfig resolved(LlmConfig config, EnvVarResolver env) {
        EnvVarResolver secretEnv = env.memoized();
        EnvVarResolver sharedEnv = secretEnv.shared();
        return new LlmConfig(
                config.id(),
                sharedEnv.resolve(config.name()),
                config.provider(),
                resolvedModel(config, secretEnv),
                sharedEnv.resolve(config.baseUrl()),
                secretEnv.resolve(config.apiKey()),
                config.defaultTemperature(),
                config.maxOutputTokens(),
                config.additionalParams(),
                config.contextWindowTokens(),
                config.isAlias(),
                config.delegatesTo(),
                config.retry(),
                config.rateLimit(),
                config.type(),
                config.capabilities(),
                config.fallbackModels(),
                config.version());
    }

    /**
     * The model a call through this config asks for, expanded from {@code env}'s shared
     * sources, for a caller that needs the model but not the key.
     *
     * @throws IllegalStateException if a placeholder has no default and no source has the variable
     */
    public static String resolvedModel(LlmConfig config, EnvVarResolver env) {
        return env.shared().resolve(config.model());
    }

    @TestOnly
    public static LlmConfig resolved(LlmConfig config, EncryptionHelper encryption) {
        return resolved(config, EnvVarResolver.system(), encryption);
    }

    /** Resolves against {@code env}, then decrypts the API key. */
    public static LlmConfig resolved(LlmConfig config, EnvVarResolver env, EncryptionHelper encryption) {
        LlmConfig r = resolved(config, env);
        return r.withApiKey(encryption.resolve(r.apiKey()));
    }
}
