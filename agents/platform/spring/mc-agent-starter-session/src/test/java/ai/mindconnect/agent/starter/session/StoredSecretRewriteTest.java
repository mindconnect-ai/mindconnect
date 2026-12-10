package ai.mindconnect.agent.starter.session;

import ai.mindconnect.agent.scope.Namespace;
import org.mockito.ArgumentCaptor;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import org.junit.jupiter.api.Test;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** At start, the ciphertexts a namespace hands through are stored in the current scheme — in every namespace. */
class StoredSecretRewriteTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final Namespace GLOBEX = new Namespace("globex");
    private static final SecretCipher ENCRYPTION = new SecretCipher("0123456789abcdef");

    /** A stored value as the scheme before AES-GCM wrote it: {@code enc:} and the Base64 of AES/ECB. */
    private static String writtenByTheEarlierScheme(String plain) {
        try {
            Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec("0123456789abcdef".getBytes(StandardCharsets.UTF_8), "AES"));
            return SecretCipher.ENC + Base64.getEncoder().encodeToString(cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static VectorStoreService storesWith(IndexView... indexes) {
        VectorStoreService stores = mock(VectorStoreService.class);
        when(stores.findIndexes()).thenReturn(List.of(indexes));
        return stores;
    }

    /** A definition of the namespace's own, as it is stored. */
    private static IndexView index(String name, String password) {
        return new IndexView(IndexDefinition.pgvector(name).withTable("kb")
                .withDatabase("jdbc:postgresql://db/kb", "kb", password), false, "Postgres (pgvector)");
    }

    @Test
    void an_api_key_of_the_earlier_scheme_is_rewritten_in_every_namespace() {
        ThreadBoundScopeSupplier scope = ThreadBoundScopeSupplier.strict();
        LlmConfigRepository configs = new InMemoryLlmConfigRepository(() -> scope.namespace().value());
        String current = ENCRYPTION.encryptTagged("sk-current");
        scope.runIn(Scope.of(ACME), () -> {
            configs.save(LlmConfig.of("earlier", StandardLlmModelProvider.ANTHROPIC, "claude-sonnet-4-6")
                    .withApiKey(writtenByTheEarlierScheme("sk-acme")));
            configs.save(LlmConfig.of("current", StandardLlmModelProvider.ANTHROPIC, "claude-sonnet-4-6")
                    .withApiKey(current));
            configs.save(LlmConfig.of("placeholder", StandardLlmModelProvider.ANTHROPIC, "claude-sonnet-4-6")
                    .withApiKey("${ANTHROPIC_API_KEY}"));
            return null;
        });
        scope.runIn(Scope.of(GLOBEX), () -> {
            configs.save(LlmConfig.of("earlier", StandardLlmModelProvider.ANTHROPIC, "claude-sonnet-4-6")
                    .withApiKey(writtenByTheEarlierScheme("sk-globex")));
            return null;
        });

        new StoredSecretRewrite(ENCRYPTION, configs, storesWith(), scope).rewriteIn(List.of(ACME, GLOBEX));

        scope.runIn(Scope.of(ACME), () -> {
            String rewritten = configs.findByName("earlier").orElseThrow().apiKey();
            assertThat(rewritten).startsWith("enc:v2:");
            assertThat(ENCRYPTION.resolve(rewritten)).isEqualTo("sk-acme");
            assertThat(configs.findByName("current").orElseThrow().apiKey()).isEqualTo(current);
            assertThat(configs.findByName("placeholder").orElseThrow().apiKey()).isEqualTo("${ANTHROPIC_API_KEY}");
        });
        scope.runIn(Scope.of(GLOBEX), () -> assertThat(ENCRYPTION.resolve(configs.findByName("earlier").orElseThrow().apiKey()))
                .isEqualTo("sk-globex"));
    }

    @Test
    void an_index_password_of_the_earlier_scheme_is_saved_in_the_current_one_and_no_other_index_is_saved() {
        IndexView builtIn = new IndexView(IndexDefinition.pgvector(IndexDefinition.DEFAULT)
                .withDatabase("jdbc:postgresql://db/kb", "kb", writtenByTheEarlierScheme("host")), true, "Postgres (pgvector)");
        VectorStoreService stores = storesWith(builtIn, index("earlier", writtenByTheEarlierScheme("pw")),
                index("current", ENCRYPTION.encryptTagged("pw")), index("placeholder", "${KB_PASSWORD}"),
                index("none", null));
        ScopeSupplier scope = ScopeSupplier.fixed(ACME);

        new StoredSecretRewrite(ENCRYPTION, new InMemoryLlmConfigRepository(() -> scope.namespace().value()), stores, scope).rewriteIn(List.of(GLOBEX));

        var saved = ArgumentCaptor.forClass(IndexDefinition.class);
        verify(stores).saveIndex(saved.capture());
        assertThat(saved.getValue().name()).isEqualTo("earlier");
        assertThat(saved.getValue().password().orElseThrow()).startsWith("enc:v2:");
        assertThat(ENCRYPTION.resolve(saved.getValue().password().orElseThrow())).isEqualTo("pw");
    }

    @Test
    void a_namespace_whose_store_cannot_be_read_does_not_stop_the_others() {
        ThreadBoundScopeSupplier scope = ThreadBoundScopeSupplier.strict();
        LlmConfigRepository configs = new InMemoryLlmConfigRepository(() -> scope.namespace().value());
        scope.runIn(Scope.of(GLOBEX), () -> {
            configs.save(LlmConfig.of("earlier", StandardLlmModelProvider.ANTHROPIC, "claude-sonnet-4-6")
                    .withApiKey(writtenByTheEarlierScheme("sk-globex")));
            return null;
        });
        VectorStoreService stores = mock(VectorStoreService.class);
        when(stores.findIndexes()).thenThrow(new IllegalStateException("no database")).thenReturn(List.of());

        new StoredSecretRewrite(ENCRYPTION, configs, stores, scope).rewriteIn(List.of(ACME, GLOBEX));

        scope.runIn(Scope.of(GLOBEX), () -> assertThat(configs.findByName("earlier").orElseThrow().apiKey()).startsWith("enc:v2:"));
        verify(stores, never()).saveIndex(any());
    }
}
