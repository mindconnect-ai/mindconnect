package ai.mindconnect.agent.plugin.toolregistry;

import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;

/**
 * What the tools on the classpath read by key, each an installation setting: the tools' keys
 * ({@code tavilyApiKey}) are their own, the settings keep the installation's names
 * ({@code tools.tavily-api-key}). The data directory and the file store are the installation's.
 */
final class ToolSetting {

    private static final Map<String, Setting<String>> BY_TOOL_KEY = new LinkedHashMap<>();

    static {
        text(ToolEnvironment.DEFAULT_BASE_DIR, "tools.base-dir", "the directory a file tool works in without one",
                System.getProperty("user.home", ""));
        // WebSearchToolFactory.API_KEY, which web_search reads typed: declared here too, since this plugin
        // knows no tool module, so that the installation knows the key before the tools are bound.
        secret("tavilyApiKey", "tools.tavily-api-key", "the Tavily API key web_search searches with");
        text("codeExecRuntime", "code-exec.runtime", "the container runtime code runs in", "auto");
        text("codeExecNetwork", "code-exec.network", "the network executed code may reach", "none");
        text("codeExecLanguages", "code-exec.languages", "the languages code may be executed in", "");
        text("codeExecMemory", "code-exec.memory", "the memory executed code may use", "512m");
        text("codeExecCpus", "code-exec.cpus", "the CPUs executed code may use", "1");
        text("codeExecTimeoutSeconds", "code-exec.timeout-seconds", "how long one execution may run", "60");
        text("codeExecIdleSeconds", "code-exec.idle-seconds", "how long an idle sandbox is kept", "600");
        // Blank follows the persistence: pgvector in the runtime's database under Postgres persistence, or in
        // the database vector-store.url names; files otherwise. No vector store keeps its index in memory.
        BY_TOOL_KEY.put("vectorStorePersistence", Setting.of("vector-store.persistence",
                        "where the vector stores keep their indexes: file or postgres (pgvector); blank follows "
                                + "persistence, or vector-store.url",
                        text -> text.isBlank() ? "" : InstallationSetting.oneOf(text,
                                Set.of(InstallationSetting.FILE, InstallationSetting.POSTGRES), "vector store"))
                .formerly("vector-store.backend").formerValue("pgvector", InstallationSetting.POSTGRES)
                .formerValue(InstallationSetting.MEMORY, InstallationSetting.FILE).defaultsTo(""));
        text("vectorStoreUrl", "vector-store.url", "where the vector store is", "");
        text("vectorStoreUser", "vector-store.user", "who the vector store is opened as", "");
        secret("vectorStorePassword", "vector-store.password", "the vector store's password");
        text("vectorStoreEmbeddingConfig", "vector-store.embedding-config",
                "the LLM configuration that embeds for the vector stores", "embeddings");
    }

    private ToolSetting() {
    }

    private static void text(String toolKey, String key, String description, String defaultValue) {
        BY_TOOL_KEY.put(toolKey, Setting.text(key, description).defaultsTo(defaultValue));
    }

    /** A text whose value is never shown, empty by default. */
    private static void secret(String toolKey, String key, String description) {
        BY_TOOL_KEY.put(toolKey, Setting.text(key, description).defaultsTo("").asSecret());
    }

    /** Every setting a tool reads, for the registry to know and check. */
    static List<Setting<?>> all() {
        return List.copyOf(BY_TOOL_KEY.values());
    }

    /** The text set for a tool's key, the setting's default where nothing is; empty for a key no tool reads. */
    static Optional<String> of(PluginRegistry registry, String toolKey) {
        return switch (toolKey) {
            case "dataBaseDir" -> Optional.of(registry.setting(InstallationSetting.DATA_DIRECTORY).toString());
            case "fileStoreBackend" -> Optional.of(InstallationSetting.fileStorePersistence(registry));
            default -> Optional.ofNullable(BY_TOOL_KEY.get(toolKey)).map(registry::setting);
        };
    }
}
