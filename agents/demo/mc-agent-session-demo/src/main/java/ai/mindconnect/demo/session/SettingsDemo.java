package ai.mindconnect.demo.session;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.plugin.subagent.SubAgentPlugin;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.tools.web.WebSearchToolFactory;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;
import ai.mindconnect.plugin.SettingSource;

/**
 * How the plugins and tools of a runtime are configured. A setting is a typed constant of the plugin
 * or tool that reads it ({@code SubAgentPlugin.MAX_DEPTH}, {@code WebSearchToolFactory.API_KEY}),
 * and its value lives in the runtime's plugin registry. Two ways to give one: in code with
 * {@code setting(...)}, or many at once as text under their keys from a {@code SettingSource} — a map
 * here, a properties file or the environment in a program — provided in the registry the runtime is
 * built on. What is set in code comes first; what nobody sets has its default.
 *
 * <p>The list printed is {@code PluginRegistry.settings()}: the settings the installed plugins declare
 * ({@code Plugin.settings()}, such as the sub-agents' and the permissions' plugins) and those read so
 * far without being declared, such as {@code WebSearchToolFactory.API_KEY}, which the built-in tools
 * read when the runtime is built. A plugin that declares nothing and has not read a setting yet is not
 * in it, so the list is what this runtime knows, not every setting there is: the constants of the
 * plugins and tools are, each with its Javadoc.
 *
 * <p>Makes no model call. Run with:
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.SettingsDemo}
 */
public final class SettingsDemo {

    private SettingsDemo() {
    }

    public static void main(String[] args) throws IOException {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SettingSource.class, () -> SettingSource.of(Map.of(
                "agent.sub-agents.max-depth", "2",
                "agent.tools.unruled", "ask")));

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .registry(registry)
                .tools(BuiltInTools.in(Files.createTempDirectory("settings-demo")))
                // In code, ahead of the source: 3, not the source's 2.
                .setting(SubAgentPlugin.MAX_DEPTH, 3)
                // Not set where the variable is not: the tool keeps its default and web_search is not offered.
                .setting(WebSearchToolFactory.API_KEY, System.getenv("TAVILY_API_KEY"))
                .build()) {

            System.out.println("The settings of this runtime:");
            System.out.printf("  %-36s %-12s %s%n", "KEY", "VALUE", "WHAT IT DECIDES");
            for (Setting<?> setting : registry.settings()) {
                String value;
                try {
                    Object read = registry.setting(setting);
                    // A setting that may stay unset reads as an Optional: its value, or nothing.
                    read = read instanceof Optional<?> optional ? optional.map(String::valueOf).orElse("") : read;
                    // A key or a password is said to be set, never shown.
                    value = setting.key().matches(".*(key|password|secret).*")
                            ? (read.toString().isBlank() ? "(not set)" : "(set)")
                            : String.valueOf(read);
                } catch (IllegalStateException notSet) {
                    value = "(not set, needed only where it is read)";
                }
                System.out.printf("  %-36s %-12s %s%n", setting.key(), value, setting.description());
            }
        }
    }
}
