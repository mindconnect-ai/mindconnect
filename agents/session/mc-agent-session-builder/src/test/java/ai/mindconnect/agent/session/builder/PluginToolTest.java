package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.plugin.attachment.AttachmentPlugin;
import ai.mindconnect.agent.plugin.toolresult.ToolResultPlugin;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** The tools the runtime's plugins bring of their own are known by what each plugin says, not by a list. */
class PluginToolTest {

    private final ModelGateway model = new ModelGateway() {
        @Override
        public LlmAnswer ask(String requestId, String sessionId, LlmPrompt request, TurnEventListener events) {
            return LlmAnswer.of(List.of(TurnMessage.assistant("Hi.")), Usage.of(1, 1));
        }

        @Override
        public void cancel(String requestId) {
        }
    };

    @Test
    void each_plugin_names_the_tools_it_brings_and_whether_an_agent_binds_them() {
        AtomicReference<PluginRegistry> installed = new AtomicReference<>();
        try (SessionRuntime ignored = new SessionRuntimeBuilder().modelGateway(model)
                // The management level installs these two; a session runtime of its own adds them by hand.
                .plugin(new ToolResultPlugin(), new AttachmentPlugin())
                .plugin(Plugin.of("own-tool", registry -> {
                    installed.set(registry);
                    registry.contribute(PluginTool.class, PluginTool.offered("summon_helper"));
                })).build()) {
            PluginRegistry registry = installed.get();

            assertThat(PluginTool.names(registry)).contains("run_agent", "run_agents", "list_agents",
                    "send_to_agent", "send_to_parent", "tool_search", "skill", "fetch_tool_result",
                    "view_attachment", "ask_user", "summon_helper");
            assertThat(PluginTool.offeredNames(registry)).contains("run_agent", "skill", "summon_helper")
                    .doesNotContain("ask_user");
        }
    }
}
