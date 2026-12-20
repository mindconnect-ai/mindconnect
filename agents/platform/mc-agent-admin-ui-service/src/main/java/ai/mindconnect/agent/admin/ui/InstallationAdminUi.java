package ai.mindconnect.agent.admin.ui;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.initialdata.InitialData;
import ai.mindconnect.agent.admin.ui.extension.ExtensionListPage;
import ai.mindconnect.agent.admin.ui.extension.ExtensionUiService;
import ai.mindconnect.agent.admin.ui.initialdata.InitialDataUpdateUiService;
import ai.mindconnect.agent.management.initialdata.BundledSeedReader;
import ai.mindconnect.agent.management.initialdata.InitialDataUpdateService;
import ai.mindconnect.agent.management.initialdata.NamespaceSeeder;
import ai.mindconnect.agent.management.initialdata.NamespaceSeeding;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.common.Facade;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.extension.port.out.InstalledSeedRepository;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

/**
 * Admin UI, installation part: the seeding from every jar's initial-data/, the initial data updates screen and
 * the extensions screen.
 */
@Facade
public final class InstallationAdminUi {

    static final List<Class<?>> REQUIRED_SERVICES = List.of(ObjectMapper.class, LlmConfigRepository.class,
            SkillRepository.class, ExtensionService.class, JsonMapperFactory.class, InstalledSeedRepository.class);

    private final NamespaceSeeding namespaceSeeding;
    private final InitialDataUpdateService initialDataUpdateService;
    private final InitialDataUpdateUiService initialDataUpdateUiService;
    private final ExtensionUiService extensionUiService;

    public InstallationAdminUi(AdminUiInput input) {
        ManagementRuntime runtime = input.runtime();
        ObjectMapper objectMapper = runtime.get(ObjectMapper.class);
        LlmConfigRepository llmConfigRepository = runtime.get(LlmConfigRepository.class);
        AgentManagement agentManagement = runtime.agentManagement();
        SkillRepository skillRepository = runtime.get(SkillRepository.class);
        WorkflowDataRepository workflowDataRepository = input.workflowDataRepository();
        ExtensionService extensionService = runtime.get(ExtensionService.class);
        BundledSeedReader bundledSeedReader = new BundledSeedReader(objectMapper, BundledSeedReader.CLASSPATH,
                InitialData::onClasspath, runtime.get(JsonMapperFactory.class));

        this.initialDataUpdateService = new InitialDataUpdateService(llmConfigRepository, agentManagement,
                skillRepository, workflowDataRepository, objectMapper, runtime.find(SecretCipher.class),
                bundledSeedReader);
        this.namespaceSeeding = new NamespaceSeeding(new NamespaceSeeder(bundledSeedReader, llmConfigRepository,
                agentManagement, skillRepository, workflowDataRepository, runtime.get(InstalledSeedRepository.class),
                extensionService), runtime);

        this.initialDataUpdateUiService = new InitialDataUpdateUiService(initialDataUpdateService);
        this.extensionUiService = new ExtensionUiService(extensionService,
                manifests -> new ExtensionListPage.Classpath(input.extensionInput().extensionAudit().unmanaged(),
                        input.extensionInput().contributionChecker()
                                .map(checker -> checker.checkAll(manifests)).orElse(Map.of())),
                () -> namespaceSeeding.extensionsChanged().map(NamespaceSeeder.Report::installed).orElse(List.of()));
    }

    public List<Object> endpoints() {
        return List.of(initialDataUpdateUiService, extensionUiService);
    }

    public NamespaceSeeding namespaceSeeding() {
        return namespaceSeeding;
    }

    public InitialDataUpdateService initialDataUpdateService() {
        return initialDataUpdateService;
    }

    public InitialDataUpdateUiService initialDataUpdateUiService() {
        return initialDataUpdateUiService;
    }

    public ExtensionUiService extensionUiService() {
        return extensionUiService;
    }
}
