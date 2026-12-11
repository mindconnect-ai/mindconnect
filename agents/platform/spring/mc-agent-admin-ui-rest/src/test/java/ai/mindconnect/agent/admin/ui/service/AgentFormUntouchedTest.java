package ai.mindconnect.agent.admin.ui.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.agent.admin.ui.component.AgentFormComponent;
import ai.mindconnect.agent.admin.ui.component.ToolFormComponent;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.initialdata.SeedReader;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.chat.ui.rest.FormBody;
import ai.mindconnect.initialdata.spring.InitialDataPatternResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;

/**
 * Saving a form as it was opened changes nothing, whatever the form could not show of the agent or
 * the tool; what the user changes is applied, and only that.
 */
class AgentFormUntouchedTest {

    private final ObjectMapper json = new JsonMapperFactory(List.of(new IdJsonModule())).create()
            .registerModule(new JavaTimeModule()).disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private final SeedReader seeds = new SeedReader(json,
            pattern -> InitialDataPatternResolver.resolve("classpath*:initial-data/" + pattern));
    private final InMemoryLlmConfigRepository llmConfigs = new InMemoryLlmConfigRepository(TenantScope.local());

    private static ManagedAgent agent(AgentDefinition definition) {
        return new ManagedAgent(AgentId.random(), definition, Optional.empty(), Optional.empty(), Optional.empty(),
                ManagedAgent.Status.ACTIVE, Optional.empty(), Optional.empty(), 3);
    }

    private static ManagedAgent agent(ModelSettings model, Map<String, Object> metadata) {
        return agent(AgentDefinition.of("scout", model.model())
                .withDescription("d")
                .withInstructions("prompt")
                .withModelSettings(model)
                .withMaxRounds(5)
                .withMetadata(metadata));
    }

    private UiNode form(ManagedAgent agent, List<ManagedAgent> all) {
        return new AgentFormComponent(agent, new ai.mindconnect.llm.management.service.DefaultLlmConfigService(llmConfigs, new ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository(TenantScope.local())), null, all, json, null).render();
    }

    /** What a browser sends for the form as rendered, untouched. */
    private static Map<String, Object> untouched(UiNode rendered) {
        UiForm form = rendered instanceof UiForm f ? f : ((UiStack) rendered).getChildren().stream()
                .filter(UiForm.class::isInstance).map(UiForm.class::cast).findFirst().orElseThrow();
        return new HashMap<>(FormChanges.shown(form));
    }

    private ManagedAgent saved(ManagedAgent agent, List<ManagedAgent> all, Map<String, Object> body) {
        return new AgentForm(json).agent(agent, form(agent, all), new FormBody(body));
    }

    private ManagedAgent savedUntouched(ManagedAgent agent, List<ManagedAgent> all) {
        return saved(agent, all, untouched(form(agent, all)));
    }

    @Test
    void every_shipped_agent_saved_untouched_is_the_agent_it_was() {
        seeds.llmConfigs().forEach(llmConfigs::save);
        List<ManagedAgent> shipped = seeds.agents();
        assertThat(shipped).hasSizeGreaterThan(10);

        for (ManagedAgent agent : shipped) {
            assertThat(savedUntouched(agent, shipped)).as(agent.definition().name()).isEqualTo(agent);
        }
    }

    @Test
    void a_new_agent_saved_as_shown_runs_on_the_default_config_and_names_nothing_it_was_not_given() {
        llmConfigs.save(LlmConfig.of("cheap", StandardLlmModelProvider.ANTHROPIC, "m").withApiKey("k"));
        llmConfigs.save(LlmConfig.of("default", StandardLlmModelProvider.ANTHROPIC, "m").withApiKey("k"));
        ManagedAgent blank = ManagedAgent.of(AgentDefinition.of("scout", "default"));
        UiNode newForm = new AgentFormComponent(null, new ai.mindconnect.llm.management.service.DefaultLlmConfigService(llmConfigs, new ai.mindconnect.llm.management.adapter.memory.InMemoryLlmPriceRepository(TenantScope.local())), "default", List.of(), json, null).render();
        Map<String, Object> body = untouched(newForm);
        body.put("name", "scout");

        ManagedAgent created = new AgentForm(json).agent(blank, newForm, new FormBody(body));

        assertThat(created).isEqualTo(blank);
    }

    @Test
    void what_the_form_cannot_show_is_kept_by_an_untouched_save() {
        ManagedAgent agent = agent(AgentDefinition.of("scout", "deleted-config")
                .withDescription("Finds things.\nCarefully.")
                .withInstructions("prompt")
                .withMaxRounds(5))
                .shownAs(Optional.empty(), Optional.of("TelescopeBig"), Optional.of("Hello!\nWhat shall I find?"));
        AgentDefinition named = agent.definition().withSkills(List.of("zeta", "alpha")).withSubAgents(List.of("gone"));
        agent = agent.withDefinition(ResponseReviewPlugin.withReviewers(named, List.of("gone-critic")));

        assertThat(savedUntouched(agent, List.of(agent))).isEqualTo(agent);
    }

    @Test
    void an_agent_without_sub_agents_reviewers_welcome_or_description_keeps_none() {
        ManagedAgent agent = agent(AgentDefinition.of("scout", "any")
                .withInstructions("prompt")
                .withMaxRounds(5));

        ManagedAgent saved = savedUntouched(agent, List.of(agent));

        assertThat(saved).isEqualTo(agent);
        assertThat(saved.definition().metadata()).isEmpty();
    }

    @Test
    void a_changed_field_is_applied_and_the_others_stay() {
        ManagedAgent agent = agent(ModelSettings.of("deleted-config"), Map.of())
                .shownAs(Optional.empty(), Optional.of("TelescopeBig"), Optional.of("Hi\nthere"));
        Map<String, Object> body = untouched(form(agent, List.of(agent)));
        body.put("maxIterations", 12);
        body.put("welcomeMessage", "Hello\nagain");

        ManagedAgent saved = saved(agent, List.of(agent), body);

        assertThat(saved.definition().maxRounds()).isEqualTo(12);
        assertThat(saved.welcomeMessage()).contains("Hello\nagain");
        assertThat(saved.definition().modelSettings().model()).isEqualTo("deleted-config");
        assertThat(saved.icon()).contains("TelescopeBig");
    }

    @Test
    void emptying_the_memory_field_takes_the_setting_away() {
        ManagedAgent agent = agent(ModelSettings.of("cfg"), Map.of("memory", Map.of("strategy", "window")));
        Map<String, Object> body = untouched(form(agent, List.of(agent)));
        body.put("memoryConfig", null);

        assertThat(saved(agent, List.of(agent), body).definition().metadata()).doesNotContainKey("memory");
    }

    @Test
    void a_form_that_sends_no_memory_field_leaves_the_setting_as_it_is() {
        ManagedAgent agent = agent(ModelSettings.of("cfg"), Map.of("memory", Map.of("strategy", "full")));

        assertThat(saved(agent, List.of(agent), Map.of("name", "scout")).definition().metadata())
                .containsEntry("memory", Map.of("strategy", "full"));
    }

    @Test
    void a_tool_saved_untouched_keeps_every_entry_of_its_binding() {
        ToolRegistry registry = (binding, caller) -> Optional.empty();
        ToolBinding stored = ToolBinding.of("web_search").withMetadata(ToolBindingId.METADATA_KEY, "t1")
                .withOverrides(Map.of("params", Map.of("count", 3))).withDescription("Search.\nThe web.")
                .withMetadata("note", "kept although no field shows it").withNeedsApproval(true);
        ManagedAgent agent = agent(ModelSettings.of("default"), Map.of());
        UiNode toolForm = new ToolFormComponent(agent, stored, registry, Set.of(), json).render();

        ToolBinding saved = new AgentForm(json).tool(stored, toolForm, new FormBody(untouched(toolForm)));

        assertThat(saved).isEqualTo(stored);
    }

    @Test
    void overrides_that_are_no_json_are_refused_with_a_message_instead_of_emptied() {
        ToolRegistry registry = (binding, caller) -> Optional.empty();
        ToolBinding stored = ToolBinding.of("web_search").withOverrides(Map.of("params", Map.of("count", 3)));
        ManagedAgent agent = agent(ModelSettings.of("default"), Map.of());
        UiNode toolForm = new ToolFormComponent(agent, stored, registry, Set.of(), json).render();
        Map<String, Object> body = untouched(toolForm);
        body.put("overrides", "{ not json");

        assertThatThrownBy(() -> new AgentForm(json).tool(stored, toolForm, new FormBody(body)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("overrides");
    }
}
