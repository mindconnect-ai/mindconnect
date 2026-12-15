package ai.mindconnect.agent.session.plugin;

import java.time.Clock;
import java.util.List;

import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.BackgroundModel;
import ai.mindconnect.agent.session.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.port.out.TokenCounter;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;

/**
 * What the session level has when nobody chose: one fixed namespace with nobody acting, and
 * sessions kept as long as the process. Each is a default — a plugin that provides a scope of its
 * own, or keeps sessions on files or in Postgres, takes its place whatever the order they are
 * installed in. The store is the one over whichever repositories there are, and a length is an
 * estimate until a plugin counts with a real tokenizer.
 */
public final class SessionPlugin implements Plugin {

    /**
     * The LLM config of what the runtime does on its own account — a chat's title, a summary of older turns;
     * blank: each runs on the model of the agent whose session it is. A plugin's {@link BackgroundModel} wins.
     */
    public static final Setting<String> BACKGROUND_MODEL = Setting.text("agent.stateless.llm-config-name",
            "the LLM config of a chat's title and summaries; blank for the model of the session's agent").defaultsTo("");

    @Override
    public String name() {
        return "session";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(BACKGROUND_MODEL);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provideDefault(ScopeSupplier.class, () -> ScopeSupplier.local());
        registry.provideDefault(TokenCounter.class, () -> TokenCounter.ESTIMATE);
        registry.provideDefault(SessionRepository.class,
                () -> new InMemorySessionRepository(registry.get(ScopeSupplier.class)));
        registry.provideDefault(SessionMessageRepository.class,
                () -> new InMemorySessionMessageRepository(registry.get(ScopeSupplier.class), Clock.systemUTC()));
        registry.provideDefault(SessionStore.class, () -> new DefaultSessionStore(
                registry.get(SessionRepository.class), registry.get(SessionMessageRepository.class)));
        String background = registry.getSetting(BACKGROUND_MODEL);
        if (!background.isBlank()) {
            registry.provideDefault(BackgroundModel.class, () -> BackgroundModel.named(background));
        }
    }
}
