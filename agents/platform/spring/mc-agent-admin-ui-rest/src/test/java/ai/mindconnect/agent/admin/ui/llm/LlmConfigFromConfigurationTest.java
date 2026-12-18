package ai.mindconnect.agent.admin.ui.llm;

import ai.mindconnect.agent.admin.RegistryRuntime;
import ai.mindconnect.llm.management.adapter.secret.LlmConfigResolver;
import ai.mindconnect.llm.model.catalog.ModelListingProbe;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import ai.mindconnect.agent.admin.ui.common.DefinitionAccess;
import ai.mindconnect.agent.admin.ui.common.TestAccess;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.adapter.memory.CompositeLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.ReadOnlyLlmConfigRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.llm.model.catalog.ProviderModelCatalog;
import ai.mindconnect.llm.model.catalog.lmstudio.LmStudioModelCatalog;
import okhttp3.OkHttpClient;

/**
 * A config the application's configuration states is listed and shown marked as such, without Edit
 * and Delete, its key masked, and its edit form is its read-only detail; a stored config is unchanged.
 */
class LlmConfigFromConfigurationTest {

    private final LlmConfig configured = LlmConfig.of("luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
            .withApiKey("${OPENAI_API_KEY}");
    private final LlmConfig stored = LlmConfig.of("claude", StandardLlmModelProvider.ANTHROPIC, "claude-sonnet-4-6")
            .withApiKey("${ANTHROPIC_API_KEY}");
    private final ReadOnlyLlmConfigRepository given = new ReadOnlyLlmConfigRepository(List.of(configured));
    private final ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository prices =
            new ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository(ai.mindconnect.scope.TenantScope.local());
    private final CompositeLlmConfigRepository configs =
            new CompositeLlmConfigRepository(InMemoryLlmConfigRepository.of(stored), given);
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final ObjectMapper json = new ObjectMapper();
    private LlmConfigUiService controller;

    LlmConfigFromConfigurationTest() {
        registry.provide(ReadOnlyLlmConfigRepository.class, () -> given);
        controller = service(TestAccess.none());
    }

    private LlmConfigUiService service(DefinitionAccess access) {
        var configService = new ai.mindconnect.llm.management.service.DefaultLlmConfigService(configs, prices);
        var pricing = new LlmPriceUiService(configService,
                new ai.mindconnect.llm.management.service.DefaultLlmPriceService(this.prices, configs),
                java.time.Clock.systemUTC(), EnvVarResolver.none());
        return new LlmConfigUiService(configService, pricing, new LmStudioModelCatalog(new OkHttpClient(), json),
                new ModelListingProbe(new ProviderModelCatalog(new OkHttpClient(), json),
                        new LlmConfigResolver(EnvVarResolver.none(), SecretCipher.noEncryption())), access,
                RegistryRuntime.over(registry));
    }

    @AfterEach
    void close() {
        registry.close();
    }

    @Test
    void the_list_marks_the_config_of_the_configuration_and_offers_no_delete_for_it() throws Exception {
        String list = json.writeValueAsString(controller.list());

        assertThat(list).contains("OPENAI · gpt-6-luna · from the application's configuration (read-only)");
        assertThat(list).contains("\"url\":\"/admin/llm-configs/" + stored.id().value() + "\",\"method\":\"DELETE\"")
                .doesNotContain("\"url\":\"/admin/llm-configs/" + configured.id().value() + "\",\"method\":\"DELETE\"");
        assertThat(count(list, "\"id\":\"delete\"")).as("one Delete, the stored config's").isEqualTo(1);
    }

    @Test
    void the_detail_of_the_config_of_the_configuration_is_read_only_and_masks_the_key() throws Exception {
        String detail = json.writeValueAsString(controller.detail(configured.id().value()).orElseThrow());

        // The prices are kept apart from the config and stay editable: only the config's own part is read-only.
        String config = detail.substring(0, detail.indexOf("\"id\":\"llm-pricing\""));
        assertThat(detail).contains("from the application's configuration (read-only)", "••••••••")
                .doesNotContain("${OPENAI_API_KEY}");
        assertThat(config).doesNotContain("\"id\":\"edit\"", "\"id\":\"delete\"").contains("\"id\":\"test\"");
        assertThat(withoutColumnIds(json.valueToTree(controller.editForm(configured.id().value()).orElseThrow())))
                .as("the edit form is the read-only detail")
                .isEqualTo(withoutColumnIds(json.readTree(detail)));
    }

    @Test
    void a_stored_config_keeps_edit_and_delete() throws Exception {
        String detail = json.writeValueAsString(controller.detail(stored.id().value()).orElseThrow());

        assertThat(detail).contains("\"id\":\"edit\"", "\"id\":\"delete\"").doesNotContain("application's configuration");
    }

    @Test
    void the_config_of_the_configuration_has_an_access_button_and_a_stored_one_its_forms_field() throws Exception {
        String configuredDetail = json.writeValueAsString(controller.detail(configured.id().value()).orElseThrow());
        String storedDetail = json.writeValueAsString(controller.detail(stored.id().value()).orElseThrow());

        assertThat(configuredDetail).contains("\"id\":\"access\"", "/admin/access/llm-configs/luna");
        assertThat(storedDetail).doesNotContain("\"id\":\"access\"");
    }

    @Test
    void a_manager_restricts_a_config_in_its_form_and_its_edit_form_shows_the_selection() throws Exception {
        var namespaces = new ai.mindconnect.namespace.service.DefaultNamespaceService(
                new ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository(),
                ai.mindconnect.agent.scope.Namespace.DEFAULT);
        var acme = new ai.mindconnect.agent.scope.Namespace("acme");
        var alice = ai.mindconnect.agent.UserId.of("alice");
        namespaces.create("acme", null, alice);
        namespaces.changeAccess(acme, ns -> ns.withGroup("support", java.util.Set.of()));
        controller = service(TestAccess.definitionAccess(namespaces, () -> ai.mindconnect.agent.scope.Scope.of(acme, alice)));

        assertThat(json.writeValueAsString(controller.newForm())).contains("Everyone in the namespace", "group:support");
        controller.create(java.util.Map.of("name", "opus", "provider", "ANTHROPIC", "model", "claude-opus-5",
                "apiKey", "key", "access", "SELECTED", "accessWho", List.of("group:support")));

        assertThat(namespaces.findNamespace(acme).orElseThrow().grants()).singleElement().satisfies(grant -> {
            assertThat(grant.kind()).isEqualTo(ai.mindconnect.namespace.domain.AccessGrant.Kind.LLM_CONFIG);
            assertThat(grant.name()).isEqualTo("opus");
        });
        LlmConfig opus = configs.findByName("opus").orElseThrow();
        assertThat(json.writeValueAsString(controller.editForm(opus.id().value()).orElseThrow()))
                .contains("\"value\":\"SELECTED\"");
    }

    /** A column's id is drawn afresh at each rendering; two renderings of the same screen differ only there. */
    private static JsonNode withoutColumnIds(JsonNode node) {
        if (node instanceof ObjectNode object && object.has("dataKey")) {
            object.remove("id");
        }
        node.forEach(LlmConfigFromConfigurationTest::withoutColumnIds);
        return node;
    }

    private static int count(String text, String part) {
        return text.split(java.util.regex.Pattern.quote(part), -1).length - 1;
    }
}
