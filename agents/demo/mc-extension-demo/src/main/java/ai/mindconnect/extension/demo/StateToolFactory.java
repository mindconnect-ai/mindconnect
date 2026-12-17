package ai.mindconnect.extension.demo;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolProvider;

import java.util.Optional;
import java.util.Set;

/**
 * Registered in {@code META-INF/services} and named in the manifest like the
 * dice. Unavailable on a host without the demo feature — there is no store
 * to save into.
 */
public final class StateToolFactory implements ToolProvider {

    private DemoStore<Adventure> demoStore;

    @Override
    @SuppressWarnings("unchecked")
    public void bind(ToolEnvironment env) {
        demoStore = env.find(AdventureStore.class).map(AdventureStore::store).orElse(null);
    }

    @Override
    public boolean isAvailable() {
        return demoStore != null;
    }

    @Override
    public Set<String> toolNames() { return Set.of("demo_state"); }

    @Override
    public String group() {
        return "demo";
    }

    @Override
    public Optional<Tool> create(ToolRequest request) {
        String sessionId = request.caller().flatMap(ToolCallScope::sessionId).map(SessionId::value).orElse(null);
        return Optional.of(new StateTool(demoStore, sessionId));
    }
}
