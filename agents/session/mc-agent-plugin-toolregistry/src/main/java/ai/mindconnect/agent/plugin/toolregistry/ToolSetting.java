package ai.mindconnect.agent.plugin.toolregistry;

import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import java.util.ArrayList;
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

    /**
     * Settings the tools read typed and under no key of their own, declared here for the same reason as
     * the Tavily key: {@code WebReadToolFactory.INTERNAL_ADDRESSES} and
     * {@code BashToolFactory.INHERITED_VARIABLES}.
     */
    private static final List<Setting<?>> TYPED = List.of(
            Setting.flag("tools.web.internal-addresses", "whether web_read and web_read_browser may read "
                    + "loopback, private-network and link-local addresses").defaultsTo(false),
            Setting.list("tools.bash.inherited-variables", "the server's environment variables a bash command "
                    + "inherits beyond PATH, HOME, locale and proxies").defaultsTo(List.of()));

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
        List<Setting<?>> all = new ArrayList<>(BY_TOOL_KEY.values());
        all.addAll(TYPED);
        return List.copyOf(all);
    }

    /** The text set for a tool's key, the setting's default where nothing is; empty for a key no tool reads. */
    static Optional<String> of(PluginRegistry registry, String toolKey) {
        return switch (toolKey) {
            case "dataBaseDir" -> Optional.of(registry.getSetting(InstallationSetting.DATA_DIRECTORY).toString());
            case "fileStoreBackend" -> Optional.of(InstallationSetting.fileStorePersistence(registry));
            default -> Optional.ofNullable(BY_TOOL_KEY.get(toolKey)).map(registry::getSetting);
        };
    }
}
