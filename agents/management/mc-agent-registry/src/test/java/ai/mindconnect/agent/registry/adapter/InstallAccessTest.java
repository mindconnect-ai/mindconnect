package ai.mindconnect.agent.registry.adapter;

import ai.mindconnect.agent.registry.adapter.installer.LlmConfigInstaller;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.management.service.CheckedManagement;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.management.skill.service.AccessCheckedSkillRepository;
import ai.mindconnect.agent.registry.adapter.installer.AgentDefinitionInstaller;
import ai.mindconnect.agent.registry.adapter.installer.SkillInstaller;
import ai.mindconnect.agent.registry.domain.ImportMode;
import ai.mindconnect.agent.registry.domain.ImportStatus;
import ai.mindconnect.agent.registry.domain.RegistryEntry;
import ai.mindconnect.agent.registry.domain.RegistryItemType;
import ai.mindconnect.agent.registry.port.out.RegistryInstaller;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Installing from a registry is shaping what the namespace uses: an agent, a skill and an LLM config alike are
 * installed by whoever may manage them — a manager, the system — and refused to anybody else the same way, by the
 * stores the registry hands out.
 */
class InstallAccessTest {

    private static final Namespace TEST = new Namespace("test");
    private static final UserId MANAGER = UserId.of("max");
    private static final UserId BEN = UserId.of("ben");

    private static final RegistryEntry AGENT = new RegistryEntry("web-researcher", RegistryItemType.AGENT,
            "web-researcher", null, "1.0", "agents/web-researcher.json", List.of(), null, null, List.of());
    private static final String AGENT_JSON = """
            {"name": "web-researcher", "systemPrompt": "You research.", "llmConfigName": "default", "tools": []}
            """;
    private static final RegistryEntry SKILL = new RegistryEntry("weekly-report", RegistryItemType.SKILL,
            "weekly-report", null, "1.0", "skills/weekly-report/SKILL.md", List.of(), null, null, List.of());
    private static final String SKILL_MARKDOWN = "---\nname: weekly-report\n---\nWrite the report.\n";
    private static final RegistryEntry LLM_CONFIG = new RegistryEntry("opus", RegistryItemType.LLM_CONFIG, "opus",
            null, "1.0", "llm-configs/opus.json", List.of(), null, null, List.of());
    private static final String LLM_CONFIG_JSON = """
            {"name": "opus", "provider": "ANTHROPIC", "model": "claude-opus-5", "apiKey": "${ANTHROPIC_API_KEY}"}
            """;

    private final ScopeSupplier scope = ScopeSupplier.fixed(TEST);
    private final AccessGuard managersOnly = new AccessGuard() {
        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            return allows(scope.get().user(), action, what);
        }

        @Override
        public boolean allows(UserId user, AccessAction action, AccessResource what) {
            return user == null || action != AccessAction.MANAGE || user.equals(MANAGER);
        }

        @Override
        public void require(AccessAction action, AccessResource what) {
            if (!allows(action, what)) {
                throw new AccessDeniedException(AccessPrincipal.of(scope.get()), action, what);
            }
        }
    };
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final RegistryInstaller agents;
    private final RegistryInstaller skills;
    private final RegistryInstaller llmConfigs;

    InstallAccessTest() {
        registry.provide(AccessGuard.class, () -> managersOnly);
        registry.provide(AgentRepository.class, () -> new InMemoryAgentRepository(scope));
        registry.provide(SkillRepository.class, () -> AccessCheckedSkillRepository.of(new InMemorySkillRepository(scope),
                registry));
        registry.provide(LlmConfigRepository.class, () -> new InMemoryLlmConfigRepository(TenantScope.local()));
        CheckedManagement.install(registry);
        registry.start();
        agents = new AgentDefinitionInstaller(registry.get(AgentManagement.class),
                new JsonMapperFactory(List.of(new IdJsonModule())));
        skills = new SkillInstaller(registry.get(SkillRepository.class));
        llmConfigs = new LlmConfigInstaller(registry.get(LlmConfigRepository.class),
                new JsonMapperFactory(List.of(new LlmJsonModule())));
    }

    private <T> T as(UserId user, Callable<T> body) throws Exception {
        return scope.callIn(Scope.of(TEST, user), body);
    }

    @Test
    void a_user_who_may_not_manage_is_refused_a_skill_and_an_llm_config_as_an_agent() {
        assertThatThrownBy(() -> as(BEN, () -> agents.install(AGENT, AGENT_JSON, ImportMode.OVERWRITE)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(BEN, () -> skills.install(SKILL, SKILL_MARKDOWN, ImportMode.OVERWRITE)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> as(BEN, () -> llmConfigs.install(LLM_CONFIG, LLM_CONFIG_JSON, ImportMode.OVERWRITE)))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(agents.exists("web-researcher")).isFalse();
        assertThat(skills.exists("weekly-report")).isFalse();
        assertThat(llmConfigs.exists("opus")).isFalse();
    }

    @Test
    void a_manager_and_the_system_install_a_skill_and_an_llm_config_as_an_agent() throws Exception {
        assertThat(as(MANAGER, () -> agents.install(AGENT, AGENT_JSON, ImportMode.OVERWRITE)).status())
                .isEqualTo(ImportStatus.IMPORTED);
        assertThat(as(MANAGER, () -> skills.install(SKILL, SKILL_MARKDOWN, ImportMode.OVERWRITE)).status())
                .isEqualTo(ImportStatus.IMPORTED);
        assertThat(skills.install(SKILL, SKILL_MARKDOWN, ImportMode.OVERWRITE).status())
                .as("the system").isEqualTo(ImportStatus.UPDATED);
        assertThat(agents.install(AGENT, AGENT_JSON, ImportMode.OVERWRITE).status())
                .as("the system").isEqualTo(ImportStatus.UPDATED);
        assertThat(as(MANAGER, () -> llmConfigs.install(LLM_CONFIG, LLM_CONFIG_JSON, ImportMode.OVERWRITE)).status())
                .isEqualTo(ImportStatus.IMPORTED);
        assertThat(llmConfigs.install(LLM_CONFIG, LLM_CONFIG_JSON, ImportMode.OVERWRITE).status())
                .as("the system").isEqualTo(ImportStatus.UPDATED);
    }
}
