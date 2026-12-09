package ai.mindconnect.demo.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.builder.AgentLoopBuilder;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.taskqueue.adapter.file.FileTaskQueuePlugin;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The class path of mc-agent-bundle, this demo's only mindconnect dependency, builds what the
 * bundle promises: a loop and a session runtime on files, each with the model, the built-in tools
 * and an annotated tool. Nothing asks the model. A module the bundle stops bringing fails here
 * rather than in a program at start.
 */
class AgentBundleTest {

    private static final LlmConfig MODEL = LlmConfig.builder().provider(StandardLlmModelProvider.OPENAI)
            .model("gpt-6-luna").apiKey("not-used").build();

    private static final AgentDefinition READER = AgentDefinition.builder()
            .name("reader")
            .description("Reads.")
            .instructions("You read.")
            .model("any")
            .tools("file_read", "web_read")
            .build();

    @TempDir
    Path data;

    /** A tool written as an annotated method. */
    static final class Clock {

        @ToolMethod("The hour of the day.")
        int hour(@ToolParameter("the time zone, such as UTC") String zone) {
            return 12;
        }
    }

    @Test
    void a_loop_builds_with_the_model_the_built_in_tools_and_an_annotated_tool() {
        try (AgentLoop loop = new AgentLoopBuilder().model(MODEL).instructions("You tell the time.")
                .builtInTools(BuiltInTools.in(data))
                .tool(MethodTool.of(new Clock()::hour)).build()) {
            assertThat(loop).isNotNull();
        }
    }

    @Test
    void a_session_runtime_on_files_builds_and_offers_the_built_in_file_and_web_tools() {
        PluginRegistry registry = new DefaultPluginRegistry();
        try (SessionRuntime runtime = new SessionRuntimeBuilder().model(MODEL).registry(registry)
                .builtInTools(BuiltInTools.in(data))
                .plugin(new FileSessionRepositoryPlugin())
                .plugin(new FileTaskQueuePlugin())
                .setting(InstallationSetting.DATA_DIRECTORY, data)
                .without(SessionTitleGeneratorPlugin.class)
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(READER));

            ToolResolver tools = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class))
                    .forSession(READER, session);
            assertThat(tools.resolve("file_read")).isPresent();
            assertThat(tools.resolve("web_read")).isPresent();
        }
    }
}
