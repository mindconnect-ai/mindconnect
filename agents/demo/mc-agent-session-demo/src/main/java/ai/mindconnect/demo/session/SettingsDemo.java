package ai.mindconnect.demo.session;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;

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
 * built on. What is set in code comes first; what nobody sets has its default. The registry says
 * which settings there are: every one an installed plugin declared or a tool read, printed below.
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
            for (Setting<?> setting : registry.settings()) {
                String value;
                try {
                    Object read = registry.setting(setting);
                    value = setting.key().endsWith("api-key") ? (read.toString().isBlank() ? "(not set)" : "(set)")
                            : String.valueOf(read);
                } catch (IllegalStateException notSet) {
                    value = "(not set, needed only where it is read)";
                }
                System.out.printf("  %-36s %-12s %s%n", setting.key(), value, setting.description());
            }
        }
    }
}
