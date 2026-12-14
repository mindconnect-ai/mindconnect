package ai.mindconnect.agent.api.service.agent;

import ai.mindconnect.agent.api.service.RegistryRuntime;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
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

/** The rules every agent keeps whoever changes it, and what of it is the store's: for the API and the screens alike. */
class AgentEditingServiceTest {

    private static final Path AREA = Path.of("/data/test").toAbsolutePath();

    private final AgentManagement agents = new RepositoryAgentManagement(new InMemoryAgentRepository(ScopeSupplier.local()));
    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final AgentEditingService service = new AgentEditingService(RegistryRuntime.over(registry), () -> PluginTool.offeredNames(registry));

    AgentEditingServiceTest() {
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

    private ManagedAgent update(ManagedAgent agent, java.util.function.UnaryOperator<AgentDefinition> change) {
        return service.update(agent.id(), Optional.empty(), stored -> stored.withDefinition(change.apply(stored.definition())));
    }

    private ManagedAgent withTools(ManagedAgent agent, ToolBinding... tools) {
        return update(agent, definition -> definition.withToolBindings(tools));
    }

    private static void assertCode(ThrowingCallable call, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    @Test
    void anAgentIsShownWithoutTheIdItsDefinitionCarriesForTheTools() {
        ManagedAgent stored = scout();

        assertThat(agents.findAgentById(stored.id()).orElseThrow().definition().metadata())
                .containsKey(AgentDefinition.AGENT_ID);
        assertThat(service.getAgent(stored.id()).definition().metadata()).doesNotContainKey(AgentDefinition.AGENT_ID);
        assertThat(service.getAgents()).allSatisfy(agent ->
                assertThat(agent.definition().metadata()).doesNotContainKey(AgentDefinition.AGENT_ID));
        assertThat(update(stored, definition -> definition.withMetadata(AgentDefinition.AGENT_ID, "forged"))
                .definition().metadata()).doesNotContainKey(AgentDefinition.AGENT_ID);
        assertThat(agents.findAgentById(stored.id()).orElseThrow().definition().metadata())
                .containsEntry(AgentDefinition.AGENT_ID, stored.id().value());
    }

    @Test
    void whatTheStoreOwnsOfANewAgentIsTheStores_andItIsActiveUnlessItSaysOtherwise() {
        ManagedAgent given = new ManagedAgent(AgentId.of("mine"), AgentDefinition.of("scout", "small"), Optional.empty(),
                Optional.empty(), Optional.empty(), null, Optional.of(java.time.Instant.EPOCH), Optional.empty(), 42);

        ManagedAgent created = service.create(given);

        assertThat(created.id()).isNotEqualTo(AgentId.of("mine"));
        assertThat(created.createdAt()).isPresent().isNotEqualTo(Optional.of(java.time.Instant.EPOCH));
        assertThat(created.version()).isEqualTo(1);
        assertThat(created.status()).isEqualTo(ManagedAgent.Status.ACTIVE);
        assertThat(service.create(given.withDefinition(AgentDefinition.of("draft", "small"))
                .withStatus(ManagedAgent.Status.DRAFT)).status()).isEqualTo(ManagedAgent.Status.DRAFT);
    }

    @Test
    void aValueTheRuntimeRefusesIsInvalid_andChangesNothing() {
        ManagedAgent stored = scout();

        assertCode(() -> update(stored, definition -> definition.withName(" ")), "INVALID");
        assertCode(() -> update(stored, definition -> definition.withModel("")), "INVALID");
        assertCode(() -> update(stored, definition -> definition.withMaxRounds(0)), "INVALID");
        assertCode(() -> update(stored, definition -> definition.withMetadata("maxResultChars", -1)), "INVALID");
        assertCode(() -> service.update(stored.id(), Optional.empty(), agent -> agent.withStatus(null)), "INVALID");
        assertCode(() -> service.create(ManagedAgent.of(AgentDefinition.of("poet", "small").withMaxRounds(0))),
                "INVALID");
        assertThat(agents.findAgentById(stored.id())).contains(stored);
    }

    @Test
    void aMemorySettingNoTurnCouldRunWithIsInvalid() {
        ManagedAgent stored = scout();

        assertCode(() -> update(stored, definition -> definition.withMetadata("memory",
                Map.of("strategy", "forget-everything"))), "INVALID");
        assertCode(() -> update(stored, definition -> definition.withMetadata("memory", "window")), "INVALID");
        assertThat(update(stored, definition -> definition.withMetadata("memory", Map.of("strategy", "window")))
                .definition().metadata()).containsEntry("memory", Map.of("strategy", "window"));
    }

    @Test
    void aToolPathOutsideTheNamespacesDirectoryIsInvalid_aToolStoredSoBeforeIsLeftAlone() {
        ToolBinding outside = ToolBinding.of("read").withOverrides(Map.of("baseDir", "/"));
        ToolBinding inside = ToolBinding.of("read").withOverrides(Map.of("baseDir", AREA.resolve("docs").toString()));
        ManagedAgent stored = scout();

        assertCode(() -> withTools(stored, outside), "INVALID");
        assertCode(() -> service.create(ManagedAgent.of(AgentDefinition.of("poet", "small").withToolBindings(outside))),
                "INVALID");
        assertThat(withTools(stored, inside).definition().tools()).hasSize(1);

        ManagedAgent old = agents.update(stored.id(), agent -> agent.withDefinition(agent.definition()
                .withToolBindings(ToolBindingId.entry(outside))));
        ManagedAgent added = service.changeTools(old.id(), tools -> append(tools, ToolBinding.of("bash")));
        assertThat(added.definition().tools()).extracting(ToolBinding::name).containsExactly("read", "bash");
        assertThat(update(added, definition -> definition.withDescription("Still reads /.")).definition().tools())
                .hasSize(2);
    }

    private static List<ToolBinding> append(List<ToolBinding> tools, ToolBinding tool) {
        var all = new java.util.ArrayList<>(tools);
        all.add(tool);
        return all;
    }

    @Test
    void twoToolsOfOneNameAreInvalid_twoStoredSoBeforeAreLeftAlone() {
        ManagedAgent stored = scout();

        assertCode(() -> withTools(stored, ToolBinding.of("bash"), ToolBinding.of("bash")), "INVALID");
        assertCode(() -> service.changeTools(stored.id(), tools -> List.of(ToolBinding.of("bash"),
                ToolBinding.of("bash"))), "INVALID");

        ManagedAgent twice = agents.update(stored.id(), agent -> agent.withDefinition(agent.definition()
                .withToolBindings(ToolBindingId.entry("bash"), ToolBindingId.entry("bash"), ToolBindingId.entry("grep"))));
        ManagedAgent changed = service.changeTools(twice.id(), tools -> tools.subList(0, 2));
        assertThat(changed.definition().tools()).extracting(ToolBinding::name).containsExactly("bash", "bash");
    }

    @Test
    void aBareBindingOfAToolThePluginsOfferIsDropped_aShapedOneStays() {
        ManagedAgent saved = withTools(scout(), ToolBinding.of("remember"), ToolBinding.of("bash"),
                ToolBinding.of("remember").withNeedsApproval(true));

        assertThat(saved.definition().tools()).extracting(ToolBinding::name).containsExactly("bash", "remember");
        assertThat(saved.definition().tools().get(1).needsApproval()).isTrue();
    }

    @Test
    void everyToolIsGivenAnId_andAnIdSentIsKept() {
        ManagedAgent stored = scout();
        ToolBinding named = ToolBinding.of("grep").withMetadata(ToolBindingId.METADATA_KEY, "t-1");

        List<ToolBinding> tools = withTools(stored, ToolBinding.of("bash"), named).definition().tools();

        assertThat(tools).allSatisfy(tool -> assertThat(tool.metadata()).containsKey(ToolBindingId.METADATA_KEY));
        assertThat(ToolBindingId.ofOrRandom(tools.get(1))).isEqualTo(ToolBindingId.of("t-1"));
        ManagedAgent changed = service.changeTools(stored.id(), all -> append(all, ToolBinding.of("glob")));
        assertThat(changed.definition().tools().get(2).metadata()).containsKey(ToolBindingId.METADATA_KEY);
    }

    @Test
    void aVersionGivenMustBeTheStoredOne_withoutOneTheChangeIsMadeToTheAgentAsStored() {
        ManagedAgent stored = scout();
        update(stored, definition -> definition.withDescription("Finds more."));

        assertThatThrownBy(() -> service.update(stored.id(), Optional.of(stored.version()),
                agent -> agent.shownAs(agent.group(), Optional.of("map"), agent.welcomeMessage())))
                .isInstanceOf(StaleVersionException.class);
        ManagedAgent changed = service.update(stored.id(), Optional.empty(),
                agent -> agent.shownAs(agent.group(), Optional.of("map"), agent.welcomeMessage()));
        assertThat(changed.version()).isEqualTo(3);
        assertThat(changed.definition().description()).isEqualTo("Finds more.");
        assertThat(service.update(stored.id(), Optional.of(3L),
                agent -> agent.shownAs(agent.group(), Optional.of("globe"), agent.welcomeMessage())).icon())
                .contains("globe");
    }

    @Test
    void theDefaultModelIsTheRuntimes_andNoneWhereItHasNone() {
        assertThat(service.defaultModel()).isEmpty();

        registry.provide(DefaultModel.class, () -> new DefaultModel("house"));

        assertThat(service.defaultModel()).contains("house");
    }

    @Test
    void aMissingAgentIsNotFound() {
        AgentId missing = AgentId.of("missing");

        assertCode(() -> service.getAgent(missing), "NOT_FOUND");
        assertCode(() -> service.update(missing, Optional.empty(), agent -> agent), "NOT_FOUND");
        assertCode(() -> service.copy(missing), "NOT_FOUND");
        assertCode(() -> service.delete(missing), "NOT_FOUND");
    }
}
