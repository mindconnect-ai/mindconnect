package ai.mindconnect.agent.admin.service;

import ai.mindconnect.agent.management.initialdata.NamespaceSeeding;
import ai.mindconnect.agent.management.initialdata.NamespaceSeeder;
import ai.mindconnect.agent.management.initialdata.BundledSeedReader;
import ai.mindconnect.agent.management.initialdata.MigrationService;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.extension.port.in.ExtensionService;
import ai.mindconnect.extension.port.out.InstalledSeedRepository;
import ai.mindconnect.initialdata.spring.InitialDataPatternResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Optional;

/** Makes what reads the seeds every jar ships under {@code initial-data/}: the seeding and the Migrations screen. */
@Configuration(proxyBeanMethods = false)
public class SeedingConfig {

    @Bean
    MigrationService migrationService(LlmConfigRepository llmConfigRepository, AgentManagement agentManagement,
                                      SkillRepository skillRepository, WorkflowDataRepository workflowDataRepository,
                                      ObjectMapper objectMapper, Optional<SecretCipher> encryption,
                                      JsonMapperFactory json) {
        return new MigrationService(llmConfigRepository, agentManagement, skillRepository, workflowDataRepository,
                objectMapper, encryption, bundledSeedReader(objectMapper, json));
    }

    @Bean
    NamespaceSeeding namespaceSeeding(LlmConfigRepository llmConfigRepository, AgentManagement agentManagement,
                                      SkillRepository skillRepository, WorkflowDataRepository workflowDataRepository,
                                      InstalledSeedRepository installedSeedRepository,
                                      ExtensionService extensionService, ObjectMapper objectMapper,
                                      ObjectProvider<ScopeSupplier> scope, ObjectProvider<NamespaceService> namespaces,
                                      JsonMapperFactory json) {
        NamespaceSeeder seeder = new NamespaceSeeder(bundledSeedReader(objectMapper, json), llmConfigRepository,
                agentManagement, skillRepository, workflowDataRepository, installedSeedRepository, extensionService);
        return new NamespaceSeeding(seeder, () -> Optional.ofNullable(scope.getIfAvailable()),
                () -> Optional.ofNullable(namespaces.getIfAvailable()));
    }

    /** The seeding hooks into the scope once every bean is there — a binding before would find repositories half built. */
    @Bean
    SmartInitializingSingleton namespaceSeedingOnFirstUse(NamespaceSeeding seeding) {
        return seeding::seedOnFirstUse;
    }

    private static BundledSeedReader bundledSeedReader(ObjectMapper objectMapper, JsonMapperFactory json) {
        return new BundledSeedReader(objectMapper, BundledSeedReader.CLASSPATH, InitialDataPatternResolver::resolve, json);
    }
}
