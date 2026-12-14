package ai.mindconnect.agent.tools.usermemory.plugin;

import ai.mindconnect.agent.tools.usermemory.adapter.memory.InMemoryUserMemoryRepository;
import ai.mindconnect.agent.tools.usermemory.MemoryIndex;
import ai.mindconnect.agent.tools.usermemory.MemoryReach;
import ai.mindconnect.agent.tools.usermemory.MemoryReadTool;
import ai.mindconnect.agent.tools.usermemory.MemoryWriteTool;
import ai.mindconnect.agent.tools.usermemory.UserMemoryRepository;
import ai.mindconnect.agent.tools.usermemory.UserMemoryService;
import ai.mindconnect.agent.tools.usermemory.OwnMemoryService;
import ai.mindconnect.agent.tools.usermemory.ScopedOwnMemoryService;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Provides the {@link UserMemoryService} and the scope's user's
 * {@link OwnMemoryService}, and puts the memory index into the
 * instructions of agents that have a memory tool; read-only with
 * {@code memory_read} alone.
 */
public final class UserMemoryPlugin implements Plugin {

    /**
     * The key in an agent's metadata of the id its own memory is filed
     * under; an agent without one has no memory of its own to list.
     */
    public static final String AGENT_ID = "id";

    /** The key in a tool binding's metadata of what the operator set for the tool; see {@link MemoryReach#OVERRIDE}. */
    public static final String OVERRIDES = "overrides";

    @Override
    public String name() {
        return "user-memory";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provideDefault(UserMemoryRepository.class,
                () -> new InMemoryUserMemoryRepository(registry.get(ScopeSupplier.class)));
        // On the store the runtime keeps memories in; made on first use, when the store is there.
        registry.provide(UserMemoryService.class,
                () -> new UserMemoryService(registry.get(UserMemoryRepository.class)));
        registry.provide(OwnMemoryService.class,
                () -> new ScopedOwnMemoryService(registry.get(UserMemoryService.class), registry.get(ScopeSupplier.class)));
        Supplier<MemoryIndex> index = new Supplier<>() {
            private MemoryIndex made;

            @Override
            public synchronized MemoryIndex get() {
                if (made == null) {
                    made = new MemoryIndex(registry.get(UserMemoryService.class));
                }
                return made;
            }
        };
        registry.after(SessionHook.INSTRUCTIONS,
                (context, instructions) -> instructions + section(index.get(), context));
    }

    private static String section(MemoryIndex index, AgentContext context) {
        AgentDefinition agent = context.agent();
        Optional<ToolBinding> write = agent.binding(MemoryWriteTool.NAME);
        Optional<ToolBinding> read = agent.binding(MemoryReadTool.NAME);
        if (context.session().userId() == null || (write.isEmpty() && read.isEmpty())) {
            return "";
        }
        // The write tool's setting decides when there is one: it is the tool that changes the memory.
        MemoryReach reach = MemoryReach.of(write.or(() -> read).orElseThrow().metadata().get(OVERRIDES)
                instanceof Map<?, ?> overrides ? (Map<String, ?>) overrides : null);
        return index.render(context.session().userId(),
                agent.metadata().get(AGENT_ID) instanceof String id ? AgentId.of(id) : null, reach,
                write.isPresent());
    }
}
