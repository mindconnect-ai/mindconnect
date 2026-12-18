package ai.mindconnect.agent.admin.ui.profile;

import ai.mindconnect.agent.admin.ui.profile.UserMemoryComponent.OwnRow;
import ai.mindconnect.agent.admin.ui.profile.UserMemoryComponent.Row;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.admin.RegistryRuntime;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tools.usermemory.adapter.memory.InMemoryUserMemoryRepository;
import ai.mindconnect.agent.management.service.RepositoryAgentManagement;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.tools.usermemory.MemoryEntry;
import ai.mindconnect.agent.tools.usermemory.MemoryType;
import ai.mindconnect.agent.tools.usermemory.NewMemory;
import ai.mindconnect.agent.tools.usermemory.UserMemoryService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The profile's "Memory" tab lists the signed-in user's entries — shared and
 * each agent's, the agent by name — and a user reaches only their own: a row
 * names agent and entry, never the user, so it opens the caller's entry or none.
 */
class UserMemoryUiServiceTest {

    private static final Instant NOW = Instant.parse("2026-09-26T10:00:00Z");
    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");

    private final UserMemoryService memory = new UserMemoryService(new InMemoryUserMemoryRepository(ScopeSupplier.local()));
    private final AgentManagement agents = new RepositoryAgentManagement(
            new InMemoryAgentRepository(ScopeSupplier.withHome(new Namespace("test"))));
    private final UserMemoryUiService service =
            new UserMemoryUiService(RegistryRuntime.over(registry()));

    @Test
    void theTabListsTheUsersOwnEntriesWithTheAgentByName() throws Exception {
        AgentId secretary = AgentId.of(agents.create(ManagedAgent.of(AgentDefinition.of("secretary", "any")
                .withDescription("d")
                .withInstructions("p")
                .withMaxRounds(5))).id().value());
        memory.write(NewMemory.of(ALICE, "role", MemoryType.USER, "Head of purchasing")
                .withContent("Leads purchasing."));
        memory.write(NewMemory.of(ALICE, "travel", MemoryType.PROJECT, "Books via Egencia")
                .withAgentId(secretary).withContent("c"));
        memory.write(NewMemory.of(BOB, "bobs", MemoryType.USER, "Bob's own").withContent("c"));

        String tab = json(service.tab(ALICE).orElseThrow());

        assertThat(tab).contains(UserMemoryComponent.PROFILE_TABLE_ID, "Head of purchasing", "Books via Egencia",
                "Shared by all agents", "Agent: secretary").doesNotContain("Bob's own");
    }

    @Test
    void viewOpensTheEntryInADialog() throws Exception {
        MemoryEntry entry = memory.write(NewMemory.of(ALICE, "role", MemoryType.USER, "Head of purchasing")
                .withContent("Leads **purchasing**.")).entry();

        String patch = json(service.detail(user("alice"), OwnRow.of(entry).id()));

        assertThat(patch).contains(UserMemoryComponent.DIALOG_ID, "Leads **purchasing**.");
    }

    @Test
    void deleteRemovesTheEntryAndRedrawsTheTable() throws Exception {
        AgentId secretary = AgentId.of("secretary");
        MemoryEntry entry = memory.write(NewMemory.of(ALICE, "travel", MemoryType.PROJECT, "Egencia")
                .withAgentId(secretary).withContent("c")).entry();

        String patch = json(service.delete(user("alice"), OwnRow.of(entry).id()));

        assertThat(patch).contains("Memory deleted", UserMemoryComponent.PROFILE_TABLE_ID);
        assertThat(memory.read(ALICE, secretary, "travel")).isEmpty();
    }

    @Test
    void aRowOpensOnlyTheCallersOwnEntry() throws Exception {
        MemoryEntry bobs = memory.write(NewMemory.of(BOB, "role", MemoryType.USER, "Bob's own")
                .withContent("c")).entry();

        assertThat(json(service.detail(user("alice"), OwnRow.of(bobs).id()))).contains("Not found")
                .doesNotContain("Bob's own");
        assertThat(json(service.delete(user("alice"), OwnRow.of(bobs).id()))).contains("Not found");
        assertThat(memory.read(BOB, "role")).as("Bob's entry is untouched").isPresent();
        assertThat(json(service.delete(user("alice"), Row.of(bobs).id())))
                .as("a row id of the admin's page, the user in it, is none of the profile's").contains("Not found");
        assertThat(json(service.delete(user("alice"), "not-a-row"))).contains("Not found");
    }

    @Test
    void theProfilesRowIdCarriesAgentAndNameButNotTheUser() throws Exception {
        MemoryEntry entry = memory.write(NewMemory.of(ALICE, "role", MemoryType.USER, "Head of purchasing")
                .withContent("c")).entry();
        OwnRow row = new OwnRow(AgentId.of("00000002-0000-0000-0000-000000000012"), "a-b");

        assertThat(row.id()).matches("[A-Za-z0-9_-]+");
        assertThat(OwnRow.parse(row.id())).contains(row);
        assertThat(OwnRow.parse(new OwnRow(null, "x").id())).get().extracting(OwnRow::agentId).isNull();
        assertThat(json(service.tab(ALICE).orElseThrow())).contains(OwnRow.of(entry).id())
                .doesNotContain(Row.of(entry).id());
    }

    @Test
    void theAdminsRowIdCarriesUserAgentAndNameThroughOnePathSegment() {
        Row row = new Row(UserId.of("alice@example.com"), AgentId.of("00000002-0000-0000-0000-000000000012"), "a-b");

        assertThat(row.id()).matches("[A-Za-z0-9_-]+");
        assertThat(Row.parse(row.id())).contains(row);
        assertThat(Row.parse(new Row(ALICE, null, "x").id())).get().extracting(Row::agentId).isNull();
        assertThat(Row.parse(new OwnRow(null, "x").id())).as("a profile's row is none of the admin's").isEmpty();
    }

    @Test
    void aNoteKeepsItsLinesInTheDialog() {
        assertThat(UserMemoryComponentAccess.hardBreaks("Fact.\nWhy: asked.\n\nNext paragraph"))
                .isEqualTo("Fact.  \nWhy: asked.\n\nNext paragraph");
    }

    @Test
    void withoutTheMemoryThereIsNoTab() {
        assertThat(new UserMemoryUiService(RegistryRuntime.empty()).tab(ALICE)).isEmpty();
    }

    private PluginRegistry registry() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(UserMemoryService.class, () -> memory);
        registry.provide(AgentManagement.class, () -> agents);
        registry.start();
        return registry;
    }

    static ai.mindconnect.agent.UserId user(String name) {
        return ai.mindconnect.agent.UserId.of(name);
    }

    static String json(Object node) throws Exception {
        return new ObjectMapper().findAndRegisterModules().writeValueAsString(node);
    }
}
