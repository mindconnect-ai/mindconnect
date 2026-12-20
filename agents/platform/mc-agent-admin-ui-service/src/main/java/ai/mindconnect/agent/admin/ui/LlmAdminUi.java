package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.admin.ui.common.DefinitionAccess;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigFormUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigTestUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmPriceUiService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.common.Facade;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.gateway.configtest.LlmConfigTestService;
import ai.mindconnect.llm.management.adapter.secret.LlmConfigResolver;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.llm.management.port.in.LlmPriceService;
import ai.mindconnect.llm.model.catalog.ModelListingProbe;
import ai.mindconnect.llm.model.catalog.ProviderModelCatalog;
import ai.mindconnect.llm.model.catalog.lmstudio.LmStudioModelCatalog;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;
import java.time.Clock;

/** Admin UI, LLM part: the LLM configs with their form, test and prices, asking the model catalogs. */
@Facade
public final class LlmAdminUi {

    static final List<Class<?>> REQUIRED_SERVICES = List.of(ObjectMapper.class, SecretCipher.class, LlmPriceService.class,
            LlmConfigTestService.class);

    private final LlmConfigUiService llmConfigUiService;
    private final LlmConfigFormUiService llmConfigFormUiService;
    private final LlmConfigTestUiService llmConfigTestUiService;
    private final LlmPriceUiService llmPriceUiService;

    public LlmAdminUi(AdminUiInput input, DefinitionAccess definitionAccess) {
        ManagementRuntime runtime = input.runtime();
        ObjectMapper objectMapper = runtime.get(ObjectMapper.class);
        SecretCipher encryption = runtime.get(SecretCipher.class);
        EnvVarResolver environment = runtime.find(EnvVarResolver.class).orElseGet(EnvVarResolver::system);
        LlmConfigService llmConfigService = input.llmConfigService();

        LmStudioModelCatalog lmStudioCatalog = new LmStudioModelCatalog(input.host().httpClient(), objectMapper);
        ModelListingProbe providerListing = new ModelListingProbe(
                new ProviderModelCatalog(input.host().httpClient(), objectMapper), new LlmConfigResolver(environment, encryption));

        this.llmPriceUiService = new LlmPriceUiService(llmConfigService, runtime.get(LlmPriceService.class),
                Clock.systemUTC(), environment);
        this.llmConfigUiService = new LlmConfigUiService(llmConfigService, llmPriceUiService, lmStudioCatalog,
                providerListing, definitionAccess, runtime);
        this.llmConfigFormUiService = new LlmConfigFormUiService(llmConfigService, encryption, lmStudioCatalog,
                providerListing);
        this.llmConfigTestUiService = new LlmConfigTestUiService(llmConfigService,
                runtime.get(LlmConfigTestService.class));
    }

    public List<Object> endpoints() {
        return List.of(llmConfigUiService, llmConfigFormUiService, llmConfigTestUiService, llmPriceUiService);
    }

    public LlmConfigUiService llmConfigUiService() {
        return llmConfigUiService;
    }

    public LlmConfigFormUiService llmConfigFormUiService() {
        return llmConfigFormUiService;
    }

    public LlmConfigTestUiService llmConfigTestUiService() {
        return llmConfigTestUiService;
    }

    public LlmPriceUiService llmPriceUiService() {
        return llmPriceUiService;
    }
}
