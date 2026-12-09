package ai.mindconnect.agent.tools.usermemory;

import java.util.Optional;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.tools.usermemory.plugin.UserMemoryPlugin;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import org.junit.jupiter.api.Test;

class UserMemoryPluginTest {

    private static final UserId ADA = UserId.of("ada");
    private static final String SECRETARY = "11111111-1111-1111-1111-111111111111";

    private final PluginRegistry registry = stored(new DefaultPluginRegistry()).install(new UserMemoryPlugin());
    private final UserMemoryService service = registry.get(UserMemoryService.class);

    private static PluginRegistry stored(PluginRegistry registry) {
        UserMemoryRepository memories = new MapUserMemoryRepository();
        registry.provide(UserMemoryRepository.class, () -> memories);
        return registry;
    }

    @Test
    void whoever_shows_the_memory_asks_the_runtime_for_it() {
        assertThat(registry.get(UserMemoryService.class)).isSameAs(service);
    }

    @Test
    void an_agent_without_a_memory_tool_reads_no_section() {
        service.write(NewMemory.of(ADA, "role", MemoryType.USER, "Head of purchasing").content("c").build());

        assertThat(instructions(List.of(ToolBinding.of("bash")))).isEqualTo("You help.");
    }

    @Test
    void an_agent_that_writes_reads_the_entries_and_how_to_keep_them() {
        service.write(NewMemory.of(ADA, "role", MemoryType.USER, "Head of purchasing").content("c").build());

        assertThat(instructions(List.of(ToolBinding.of(MemoryWriteTool.NAME))))
                .startsWith("You help.\n\n## Memory\n").contains("memory_write").contains("Head of purchasing");
    }

    @Test
    void an_agent_that_only_reads_is_told_so() {
        assertThat(instructions(List.of(ToolBinding.of(MemoryReadTool.NAME))))
                .contains("You can read it but not change it.").contains("No memories saved yet");
    }

    @Test
    void the_operators_scope_on_the_binding_decides_whose_entries_are_listed() {
        service.write(NewMemory.of(ADA, "role", MemoryType.USER, "Head of purchasing").content("c").build());
        service.write(NewMemory.of(ADA, "calendar", MemoryType.USER, "Keeps Fridays free")
                .forAgent(AgentId.of(SECRETARY)).content("c").build());
        ToolBinding own = new ToolBinding(MemoryWriteTool.NAME, false,
                Map.of(UserMemoryPlugin.OVERRIDES, Map.of(MemoryReach.OVERRIDE, "agent")));

        assertThat(instructions(List.of(own))).contains("Keeps Fridays free").doesNotContain("Head of purchasing");
    }

    private String instructions(List<ToolBinding> tools) {
        AgentDefinition agent = AgentDefinition.builder()
                .name("secretary")
                .description("Helps.")
                .instructions("You help.")
                .model("any")
                .toolBindings(tools)
                .maxRounds(5)
                .metadata(UserMemoryPlugin.AGENT_ID, SECRETARY)
                .build();
        Session session = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), null, Map.of(), Instant.EPOCH);
        return registry.run(SessionHook.INSTRUCTIONS, new AgentContext(session, agent, TurnId.of("t1")),
                ignored -> "You help.");
    }
}
