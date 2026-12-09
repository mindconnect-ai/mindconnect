package ai.mindconnect.extension.demo;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;

import java.util.Optional;

/**
 * Registered in {@code META-INF/services} and named in the manifest like the
 * dice. Unavailable on a host without the demo feature — there is no store
 * to save into.
 */
public final class StateToolFactory implements ToolFactory {

    private DemoStore<Adventure> demoStore;

    @Override
    @SuppressWarnings("unchecked")
    public void bind(ToolEnvironment env) {
        demoStore = env.get(AdventureStore.class).map(AdventureStore::store).orElse(null);
    }

    @Override
    public boolean isAvailable() {
        return demoStore != null;
    }

    @Override
    public String name() {
        return "demo_state";
    }

    @Override
    public String group() {
        return "demo";
    }

    @Override
    public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        String sessionId = caller.flatMap(ToolCallScope::sessionId).map(SessionId::value).orElse(null);
        return new StateTool(demoStore, sessionId);
    }
}
