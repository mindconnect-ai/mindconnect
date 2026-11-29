package ai.mindconnect.credentials.adapter.file;

import java.nio.file.Path;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.credentials.plugin.CredentialsPlugin;
import ai.mindconnect.credentials.plugin.CredentialsRepositoryFactory;
import ai.mindconnect.credentials.port.out.ConnectionRepository;
import ai.mindconnect.credentials.port.out.OAuthProviderRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/** The credentials on files under the data directory; the {@link CredentialsPlugin} serves them. */
public final class FileCredentialsPlugin implements Plugin {

    /** The installation's data directory: the key every store on files of an installation reads. */
    public static final Setting<Path> DATA_DIRECTORY = Setting.path("data.base-dir",
            "where the installation keeps its files, a folder per namespace below it").defaultsTo(Path.of("data"));

    @Override
    public String name() {
        return "credentials-file";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(CredentialsRepositoryFactory.class, () -> {
            Path dataDir = registry.setting(DATA_DIRECTORY);
            ObjectMapper json = registry.get(ObjectMapper.class);
            return new CredentialsRepositoryFactory() {
                @Override public ConnectionRepository connections() { return new FileConnectionRepository(dataDir, json); }
                @Override public OAuthProviderRepository oAuthProviders() {
                    return new FileOAuthProviderRepository(dataDir, json);
                }
            };
        });
    }
}
