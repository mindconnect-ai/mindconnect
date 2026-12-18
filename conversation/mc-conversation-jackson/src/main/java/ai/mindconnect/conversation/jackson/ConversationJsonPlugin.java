package ai.mindconnect.conversation.jackson;

import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.Module;

/** Contributes {@link ConversationJsonModule}, so every mapper of the runtime reads and writes messages. */
public final class ConversationJsonPlugin implements Plugin {

    @Override
    public String name() {
        return "conversation-json";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.contribute(Module.class, new ConversationJsonModule());
    }
}
