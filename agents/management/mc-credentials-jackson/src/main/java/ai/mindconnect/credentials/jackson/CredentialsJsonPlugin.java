package ai.mindconnect.credentials.jackson;

import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.Module;

/** Contributes {@link CredentialsJsonModule}, so every mapper of the runtime reads and writes stored connections. */
public final class CredentialsJsonPlugin implements Plugin {

    @Override
    public String name() {
        return "credentials-json";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.contribute(Module.class, new CredentialsJsonModule());
    }
}
