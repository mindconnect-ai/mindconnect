package ai.mindconnect.agent.api.service;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.service.RepositoryAgentManagement;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.session.setting.DefaultModel;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.service.ToolPathConfinement;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.StaleVersionException;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What an edit means for a stored agent, and the rules the tools of every agent keep: for the API and the screens alike. */
class AgentServiceTest {

    private static final Path AREA = Path.of("/data/test").toAbsolutePath();

    private final AgentManagement agents = new RepositoryAgentManagement(new InMemoryAgentRepository(ScopeSupplier.local()));
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final AgentService service = new AgentService(registry);

    AgentServiceTest() {
        registry.provide(AgentManagement.class, () -> agents);
        registry.contribute(PluginTool.class, PluginTool.offered("remember"));
        registry.provide(ToolPathConfinement.class, () -> new ToolPathConfinement(() -> AREA));
    }

    private ManagedAgent scout() {
        return agents.create(ManagedAgent.of(AgentDefinition.of("scout", "small")
                .withDescription("Finds things.").withInstructions("Look around.").withMaxRounds(7)
                .withSubAgents(List.of("helper")))
                .shownAs(Optional.of("research"), Optional.of("telescope"), Optional.of("Hello")));
    }

    private ManagedAgent update(ManagedAgent agent, AgentEdit edit) {
        return service.update(agent.id(), edit);
    }

    private static AgentTool tool(String name) {
        return new AgentTool(null, name, null, null, null, null, null, null);
    }

    private static void assertCode(ThrowingCallable call, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    @Test
    void aFieldLeftOutKeepsWhatIsStored() {
        ManagedAgent stored = scout();

        ManagedAgent same = update(stored, AgentEdit.none());

        assertThat(same.definition()).isEqualTo(stored.definition());
        assertThat(List.of(same.group(), same.icon(), same.welcomeMessage()))
                .isEqualTo(List.of(stored.group(), stored.icon(), stored.welcomeMessage()));
    }

    @Test
    void theEmptyValueClearsAField() {
        ManagedAgent stored = update(scout(), AgentEdit.none().withMaxToolResultChars(5000)
                .withMemory(Map.of("strategy", "window")).withResponseReviewers(List.of("critic"))
                .withTools(List.of(tool("bash"))));

        Agent cleared = Agent.of(update(stored, AgentEdit.none().withDescription("").withSystemPrompt("")
                .withWelcomeMessage("").withGroup("").withIcon("").withMaxToolResultChars(0).withMemory(Map.of())
                .withSubAgents(List.of()).withResponseReviewers(List.of()).withTools(List.of())));

        assertThat(cleared.description()).isEmpty();
        assertThat(cleared.systemPrompt()).isEmpty();
        assertThat(cleared.welcomeMessage()).isNull();
        assertThat(cleared.group()).isNull();
        assertThat(cleared.icon()).isNull();
        assertThat(cleared.maxToolResultChars()).isNull();
        assertThat(cleared.memory()).isNull();
        assertThat(cleared.subAgents()).isEmpty();
        assertThat(cleared.responseReviewers()).isEmpty();
        assertThat(cleared.tools()).isEmpty();
    }

    @Test
    void anotherModelKeepsTheRestOfTheModelSettings() {
        ManagedAgent stored = agents.create(ManagedAgent.of(AgentDefinition.of("scout", "small")
                .withModelSettings(ModelSettings.of("small").withTemperature(0.2).withReasoningEffort("high"))));

        ModelSettings settings = update(stored, AgentEdit.none().withLlmConfigName("large")).definition().modelSettings();

        assertThat(settings).isEqualTo(ModelSettings.of("large").withTemperature(0.2).withReasoningEffort("high"));
    }

    @Test
    void aNewAgentWithoutAModelRunsOnTheDefault_andWithoutADefaultIsRefused() {
        assertCode(() -> service.create(AgentEdit.none().withName("scout")), "INVALID");

        registry.provide(DefaultModel.class, () -> new DefaultModel("house"));
        ManagedAgent created = service.create(AgentEdit.none().withName("scout").withDescription("Finds things."));

        assertThat(created.definition().modelSettings().model()).isEqualTo("house");
        assertThat(created.definition().description()).isEqualTo("Finds things.");
        assertThat(created.version()).isEqualTo(1);
    }

    @Test
    void aNameAModelAndTheIterationsCannotBeCleared() {
        ManagedAgent stored = scout();

        assertCode(() -> service.create(AgentEdit.none().withLlmConfigName("small")), "INVALID");
        assertCode(() -> update(stored, AgentEdit.none().withName(" ")), "INVALID");
        assertCode(() -> update(stored, AgentEdit.none().withLlmConfigName("")), "INVALID");
        assertCode(() -> update(stored, AgentEdit.none().withMaxIterations(0)), "INVALID");
        assertCode(() -> update(stored, AgentEdit.none().withMaxToolResultChars(-1)), "INVALID");
        assertThat(agents.findAgentById(stored.id())).contains(stored);
    }

    @Test
    void aMemorySettingNoTurnCouldRunWithIsInvalid() {
        ManagedAgent stored = scout();

        assertCode(() -> update(stored, AgentEdit.none().withMemory(Map.of("strategy", "forget-everything"))), "INVALID");
        assertThat(Agent.of(update(stored, AgentEdit.none().withMemory(Map.of("strategy", "window")))).memory())
                .isEqualTo(Map.of("strategy", "window"));
    }

    @Test
    void skillsWithoutAModeAreInvalid() {
        ManagedAgent stored = scout();

        assertCode(() -> update(stored, AgentEdit.none().withSkills(new AgentEdit.Skills(null, List.of("release")))),
                "INVALID");
        assertThat(update(stored, AgentEdit.none().withSkills(new AgentEdit.Skills("specific", List.of("release"))))
                .definition().skills()).contains(List.of("release"));
        assertThat(update(stored, AgentEdit.none().withSkills(new AgentEdit.Skills("NONE", null)))
                .definition().skills()).contains(List.of());
        assertThat(update(stored, AgentEdit.none().withSkills(new AgentEdit.Skills("ALL", null)))
                .definition().skills()).isEmpty();
    }

    @Test
    void aToolPathOutsideTheNamespacesDirectoryIsInvalid_aToolStoredSoBeforeIsLeftAlone() {
        AgentTool outside = new AgentTool(null, "read", null, Map.of("baseDir", "/"), null, null, null, null);
        AgentTool inside = new AgentTool(null, "read", null, Map.of("baseDir", AREA.resolve("docs").toString()),
                null, null, null, null);
        ManagedAgent stored = scout();

        assertCode(() -> update(stored, AgentEdit.none().withTools(List.of(outside))), "INVALID");
        assertThat(update(stored, AgentEdit.none().withTools(List.of(inside))).definition().tools()).hasSize(1);

        ManagedAgent old = agents.update(stored.id(), agent -> agent.withDefinition(agent.definition()
                .withToolBindings(outside.toBinding())));
        ManagedAgent added = service.changeTools(old.id(), null, tools -> append(tools, ToolBinding.of("bash")));
        assertThat(added.definition().tools()).extracting(ToolBinding::name).containsExactly("read", "bash");
    }

    private static List<ToolBinding> append(List<ToolBinding> tools, ToolBinding tool) {
        var all = new java.util.ArrayList<>(tools);
        all.add(tool);
        return all;
    }

    @Test
    void twoToolsOfOneNameAreInvalid_twoStoredSoBeforeAreLeftAlone() {
        ManagedAgent stored = scout();

        assertCode(() -> update(stored, AgentEdit.none().withTools(List.of(tool("bash"), tool("bash")))), "INVALID");
        assertCode(() -> service.changeTools(stored.id(), null, tools -> List.of(ToolBinding.of("bash"),
                ToolBinding.of("bash"))), "INVALID");

        ManagedAgent twice = agents.update(stored.id(), agent -> agent.withDefinition(agent.definition()
                .withToolBindings(ToolBindingId.entry("bash"), ToolBindingId.entry("bash"), ToolBindingId.entry("grep"))));
        ManagedAgent changed = service.changeTools(twice.id(), null, tools -> tools.subList(0, 2));
        assertThat(changed.definition().tools()).extracting(ToolBinding::name).containsExactly("bash", "bash");
    }

    @Test
    void aBareBindingOfAToolThePluginsOfferIsDropped_aShapedOneStays() {
        ManagedAgent stored = scout();

        ManagedAgent saved = update(stored, AgentEdit.none().withTools(List.of(tool("remember"), tool("bash"),
                new AgentTool(null, "remember", null, null, null, null, true, null))));

        assertThat(saved.definition().tools()).extracting(ToolBinding::name).containsExactly("bash", "remember");
        assertThat(saved.definition().tools().get(1).needsApproval()).isTrue();
    }

    @Test
    void everyToolIsGivenAnId_andAnIdSentIsKept() {
        ManagedAgent stored = scout();
        AgentTool named = new AgentTool("t-1", "grep", null, null, null, null, null, null);

        List<ToolBinding> tools = update(stored, AgentEdit.none().withTools(List.of(tool("bash"), named)))
                .definition().tools();

        assertThat(tools).allSatisfy(tool -> assertThat(tool.metadata()).containsKey(ToolBindingId.METADATA_KEY));
        assertThat(ToolBindingId.ofOrRandom(tools.get(1))).isEqualTo(ToolBindingId.of("t-1"));
        ManagedAgent changed = service.changeTools(stored.id(), null, all -> append(all, ToolBinding.of("glob")));
        assertThat(changed.definition().tools().get(2).metadata()).containsKey(ToolBindingId.METADATA_KEY);
    }

    @Test
    void theToolsAsReadComeBackAsTheyWere() {
        ManagedAgent stored = update(scout(), AgentEdit.none().withTools(List.of(
                new AgentTool(null, "web_read", "Reads one page.", Map.of("fixedParameters", Map.of("site", "a.org")),
                        true, true, true, 4000), tool("bash"))));

        ManagedAgent again = update(stored, AgentEdit.none().withTools(Agent.of(stored).tools()));

        assertThat(again.definition().tools()).isEqualTo(stored.definition().tools());
        assertThat(Agent.of(again).tools()).isEqualTo(Agent.of(stored).tools());
    }

    @Test
    void aVersionGivenMustBeTheStoredOne_withoutOneTheEditIsMadeToTheAgentAsStored() {
        ManagedAgent stored = scout();
        update(stored, AgentEdit.none().withDescription("Finds more."));

        assertThatThrownBy(() -> update(stored, AgentEdit.none().withVersion(stored.version()).withIcon("map")))
                .isInstanceOf(StaleVersionException.class);
        ManagedAgent changed = update(stored, AgentEdit.none().withIcon("map"));
        assertThat(changed.version()).isEqualTo(3);
        assertThat(changed.definition().description()).isEqualTo("Finds more.");
        assertThat(update(stored, AgentEdit.none().withVersion(3L).withIcon("globe")).icon()).contains("globe");
    }

    @Test
    void aMissingAgentIsNotFound() {
        AgentId missing = AgentId.of("missing");

        assertCode(() -> service.getAgent(missing), "NOT_FOUND");
        assertCode(() -> service.update(missing, AgentEdit.none()), "NOT_FOUND");
        assertCode(() -> service.copy(missing), "NOT_FOUND");
        assertCode(() -> service.delete(missing), "NOT_FOUND");
    }
}
