package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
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
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** The tools the runtime's plugins bring of their own are known by what each plugin says, not by a list. */
class PluginToolTest {

    private final ModelGateway model = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            return LlmAnswer.of(List.of(TurnMessage.assistant("Hi.")), Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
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

    /**
     * Whether a plugin offers a tool depends on the session, so this cannot be checked for every plugin at
     * once: here each plugin of a session runtime finds the session it offers its tools in.
     */
    @Test
    void every_tool_a_plugin_adds_to_the_offer_is_one_it_names() {
        AtomicReference<PluginRegistry> installed = new AtomicReference<>();
        AgentDefinition lead = AgentDefinition.builder()
                .name("lead")
                .description("Leads.")
                .instructions("You lead.")
                .model("any")
                .toolBindings(ToolBinding.deferred("read_pdf"))
                .subAgents(List.of("helper"))
                .build();
        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(model)
                .skill(SkillDefinition.of("refunds", "How refunds go.", "Refund within 30 days."))
                .agent(AgentDefinition.builder()
                        .name("helper")
                        .description("Helps.")
                        .instructions("You help.")
                        .model("any")
                        .build())
                .plugin(new ToolResultPlugin(), new AttachmentPlugin())
                .plugin(Plugin.of("probe", installed::set)).build()) {
            Session opened = runtime.sessionService().open(SessionSpec.of(lead));
            // A sub-agent's session with a picture attached: every plugin finds a reason to offer its tools.
            Session session = new Session(opened.id(), opened.userId(), Optional.of(SessionId.of("parent")), lead,
                    Map.of(AttachmentPlugin.ATTACHMENTS, List.of(Map.of("id", "f-1", "name", "owl.png",
                            "mediaType", "image/png", "sizeBytes", 3))), opened.createdAt());

            List<String> offered = installed.get().run(SessionHook.TOOL_OFFER,
                    new AgentContext(session, lead, TurnId.of("t1")), context -> List.<ToolDefinition>of())
                    .stream().map(ToolDefinition::name).toList();

            assertThat(offered).contains("skill", "run_agent", "send_to_agent", "send_to_parent", "tool_search",
                    "fetch_tool_result", "view_attachment");
            assertThat(PluginTool.names(installed.get())).containsAll(offered);
        }
    }
}
