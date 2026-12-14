package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.api.service.skill.SkillApiService;
import ai.mindconnect.agent.api.service.RegistryRuntime;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.llm.LlmConfigApiService;
import ai.mindconnect.agent.management.skill.DefaultSkillEditingService;
import ai.mindconnect.agent.management.skill.SkillEditingService;
import ai.mindconnect.llm.gateway.configtest.DefaultLlmConfigTestService;
import ai.mindconnect.llm.gateway.configtest.LlmConfigTestService;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.jackson.LlmJsonModule;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.service.DefaultLlmConfigService;
import ai.mindconnect.namespace.access.check.AccessCheck;
import ai.mindconnect.namespace.access.check.AccessCheckedSkillRepository;
import ai.mindconnect.namespace.access.check.ReadCheckedLlmConfigService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.scope.TenantScope;

/**
 * Over REST an LLM config or a skill the caller may not read does not exist — not listed, 404 to read,
 * change, delete or test — and testing a config the caller may read but not use is a 403.
 */
class ReadAccessOverRestTest {

    private static final AccessGrantFollower UNFOLLOWED = new AccessGrantFollower() {
        @Override
        public void renamed(AccessResource from, AccessResource to) {
        }

        @Override
        public void deleted(AccessResource what) {
        }
    };

    private final NameRuleGuard guard = new NameRuleGuard(Set.of("secret"), Set.of("premium"));
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final ObjectMapper json = new ObjectMapper().registerModule(new LlmJsonModule());

    ReadAccessOverRestTest() {
        registry.provide(AccessGuard.class, () -> guard);
        registry.provide(LlmConfigTestService.class, () -> new DefaultLlmConfigTestService(mock(LlmChatGateway.class),
                Optional.empty(), Optional.empty(), Optional.empty()));
        AccessCheck.install(registry);
    }

    @Test
    void an_llm_config_one_may_not_read_does_not_exist_and_one_one_may_not_use_is_not_tested() throws Exception {
        DefaultLlmConfigService stored = new DefaultLlmConfigService(InMemoryLlmConfigRepository.of(),
                new InMemoryLlmPriceRepository(TenantScope.local()));
        LlmConfig open = stored.save(config("open"));
        LlmConfig secret = stored.save(config("secret"));
        LlmConfig premium = stored.save(config("premium"));
        LlmConfigApiService tests = new LlmConfigApiService(
                new ReadCheckedLlmConfigService(stored, () -> registry.find(AccessGuard.class)),
                RegistryRuntime.over(registry));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new LlmConfigApiController(tests))
                .setControllerAdvice(new ApiErrorAdvice(), new AccessDeniedAdvice())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(json)).build();

        mvc.perform(get("/api/llm-configs")).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", Matchers.containsInAnyOrder("open", "premium")));
        mvc.perform(get("/api/llm-configs/" + secret.id().value())).andExpect(status().isNotFound());
        mvc.perform(post("/api/llm-configs").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(secret.withModel("other"))))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/llm-configs/" + secret.id().value())).andExpect(status().isNotFound());
        mvc.perform(post("/api/llm-configs/" + secret.id().value() + "/test").contentType(MediaType.APPLICATION_JSON)
                .content("{\"message\":\"Hi\"}")).andExpect(status().isNotFound());
        mvc.perform(post("/api/llm-configs/" + premium.id().value() + "/test").contentType(MediaType.APPLICATION_JSON)
                .content("{\"message\":\"Hi\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/llm-configs/" + open.id().value() + "/test").contentType(MediaType.APPLICATION_JSON)
                .content("{\"message\":\"Hi\"}")).andExpect(status().isOk());
        assertThat(stored.findConfig(secret.id())).get().extracting(LlmConfig::model).isEqualTo("claude-opus-5");
    }

    @Test
    void a_skill_one_may_not_read_does_not_exist() throws Exception {
        SkillRepository stored = new InMemorySkillRepository(ScopeSupplier.local());
        Skill secret = stored.save(Skill.create("secret", "Hides.", "Hide.", List.of()));
        stored.save(Skill.create("open", "Shows.", "Show.", List.of()));
        PluginRegistry skills = new DefaultPluginRegistry();
        skills.provide(ScopeSupplier.class, () -> ScopeSupplier.withHome(Scope.of(Namespace.DEFAULT, UserId.of("dev"))));
        skills.provide(SkillRepository.class, () -> new AccessCheckedSkillRepository(stored, guard, UNFOLLOWED));
        skills.provide(SkillEditingService.class, () -> new DefaultSkillEditingService(skills));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SkillApiController(new SkillApiService(
                        RegistryRuntime.over(skills), AgentApiControllerAgentTest.JSON)))
                .setControllerAdvice(new ApiErrorAdvice(), new AccessDeniedAdvice()).build();

        mvc.perform(get("/api/skills")).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", Matchers.contains("open")));
        mvc.perform(get("/api/skills/" + secret.id().value())).andExpect(status().isNotFound());
        mvc.perform(get("/api/skills/" + secret.id().value() + "/markdown")).andExpect(status().isNotFound());
        mvc.perform(patch("/api/skills/" + secret.id().value()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"description\":\"Mine now.\"}")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/skills/" + secret.id().value())).andExpect(status().isNotFound());
        assertThat(stored.findById(secret.id())).get().extracting(Skill::description).isEqualTo("Hides.");
    }

    private static LlmConfig config(String name) {
        return LlmConfig.of(name, StandardLlmModelProvider.ANTHROPIC, "claude-opus-5").withApiKey("key");
    }
}
