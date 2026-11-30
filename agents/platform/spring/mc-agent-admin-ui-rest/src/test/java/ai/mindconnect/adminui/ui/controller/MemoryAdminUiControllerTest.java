package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.component.UserMemoryComponent;
import ai.mindconnect.adminui.ui.component.UserMemoryComponent.Row;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tools.usermemory.adapter.memory.InMemoryUserMemoryRepository;
import ai.mindconnect.agent.tools.usermemory.MemoryEntry;
import ai.mindconnect.agent.tools.usermemory.MemoryType;
import ai.mindconnect.agent.tools.usermemory.NewMemory;
import ai.mindconnect.agent.tools.usermemory.UserMemoryService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static ai.mindconnect.adminui.ui.controller.UserMemoryUiControllerTest.json;
import static org.assertj.core.api.Assertions.assertThat;

/** The admin sees every user's entries in the namespace, filters them by user, and deletes any. */
class MemoryAdminUiControllerTest {

    private final UserMemoryService memory = new UserMemoryService(new InMemoryUserMemoryRepository(ScopeSupplier.local()));
    private final MemoryAdminUiController controller = new MemoryAdminUiController(memory, null);

    @Test
    void thePageListsEveryUsersEntriesWithTheUser() throws Exception {
        memory.write(NewMemory.of(UserId.of("alice"), "role", MemoryType.USER, "Head of purchasing")
                .content("c").build());
        memory.write(NewMemory.of(UserId.of("bob"), "stack", MemoryType.PROJECT, "Java 21").content("c").build());

        String page = json(controller.list(null, null));

        assertThat(page).contains("/admin/memories", UserMemoryComponent.ADMIN_TABLE_ID, "Memory (2)",
                "Head of purchasing", "Java 21", "\"alice\"", "\"bob\"");
    }

    @Test
    void theFilterKeepsTheUsersWhoseIdContainsTheText() throws Exception {
        memory.write(NewMemory.of(UserId.of("alice"), "role", MemoryType.USER, "Head of purchasing")
                .content("c").build());
        memory.write(NewMemory.of(UserId.of("bob"), "stack", MemoryType.PROJECT, "Java 21").content("c").build());

        assertThat(json(controller.search(Map.of("q", "ALI")))).contains("Head of purchasing")
                .doesNotContain("Java 21");
    }

    @Test
    void anAdminDeletesAnyUsersEntry() throws Exception {
        MemoryEntry bobs = memory.write(NewMemory.of(UserId.of("bob"), "stack", MemoryType.PROJECT, "Java 21")
                .content("c").build()).entry();

        assertThat(json(controller.view(Row.of(bobs).id()))).contains("Java 21");
        assertThat(json(controller.delete(Row.of(bobs).id(), null))).contains("Memory deleted");
        assertThat(memory.list(UserId.of("bob"))).isEmpty();
    }

    @Test
    void theMemoryFilterNarrowsToTheSharedMemoryOrOneAgents() throws Exception {
        memory.write(NewMemory.of(UserId.of("alice"), "role", MemoryType.USER, "Head of purchasing")
                .content("c").build());
        memory.write(NewMemory.of(UserId.of("alice"), "travel", MemoryType.PROJECT, "Egencia")
                .forAgent(AgentId.of("sec")).content("c").build());

        assertThat(json(controller.search(Map.of("agent", "shared")))).contains("Head of purchasing")
                .doesNotContain("Egencia");
        assertThat(json(controller.search(Map.of("agent", "sec")))).contains("Egencia")
                .doesNotContain("Head of purchasing");
        assertThat(json(controller.list(null, null))).as("the filter offers the agent that keeps entries")
                .contains("Agent: sec", "All memories");
    }

    @Test
    void anAgentWithItsOwnMemoryGetsATabWithWhatItKeepsAboutItsUsers() throws Exception {
        Agent secretary = agent("secretary", "agent");
        memory.write(NewMemory.of(UserId.of("alice"), "travel", MemoryType.PROJECT, "Egencia")
                .forAgent(secretary.id()).content("c").build());
        memory.write(NewMemory.of(UserId.of("bob"), "hotel", MemoryType.PROJECT, "Marriott")
                .forAgent(secretary.id()).content("c").build());
        memory.write(NewMemory.of(UserId.of("alice"), "role", MemoryType.USER, "Head of purchasing")
                .content("c").build());

        String tab = json(controller.agentTab(secretary.id(), secretary.tools()).orElseThrow());

        assertThat(tab).contains(UserMemoryComponent.AGENT_TABLE_ID, "Egencia", "Marriott", "\"alice\"", "\"bob\"",
                "?agent=" + secretary.id().value()).doesNotContain("Head of purchasing");
    }

    @Test
    void anAgentOnTheSharedMemoryHasNoTabUnlessEntriesOfItsOwnAreLeft() throws Exception {
        Agent chat = agent("default-chat", null);
        assertThat(controller.agentTab(chat.id(), chat.tools())).isEmpty();
        assertThat(controller.agentTab(agent("plain", "user").id(), agent("plain", "user").tools())).isEmpty();

        memory.write(NewMemory.of(UserId.of("alice"), "old", MemoryType.USER, "Left from before")
                .forAgent(chat.id()).content("c").build());
        assertThat(json(controller.agentTab(chat.id(), chat.tools()).orElseThrow())).contains("left from before", "Left from before");
    }

    @Test
    void aDeleteFromTheAgentsTabRedrawsThatTable() throws Exception {
        Agent secretary = agent("secretary", "agent");
        MemoryEntry travel = memory.write(NewMemory.of(UserId.of("alice"), "travel", MemoryType.PROJECT, "Egencia")
                .forAgent(secretary.id()).content("c").build()).entry();

        String patch = json(controller.delete(Row.of(travel).id(), secretary.id().value()));

        assertThat(patch).contains(UserMemoryComponent.AGENT_TABLE_ID, "Memory deleted")
                .doesNotContain(UserMemoryComponent.ADMIN_TABLE_ID);
    }

    /** What the tab is asked with: an agent's id and its tools. */
    private record Agent(AgentId id, List<ToolBinding> tools) { }

    private static Agent agent(String name, String scope) {
        List<ToolBinding> tools = scope == null
                ? List.of(ToolBinding.of("memory_write"))
                : List.of(ToolBinding.of("memory_write").withOverrides(Map.of("scope", scope)));
        return new Agent(AgentId.random(), tools);
    }

    @Test
    void withoutTheMemoryThePageSaysSo() throws Exception {
        assertThat(json(new MemoryAdminUiController((UserMemoryService) null, null).list(null, null))).contains("keeps no memory");
    }
}
