package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.agent.tool.port.out.ToolProvider;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.schema.Schema;

/**
 * What an application sets under {@code mindconnect.agent.tools.permission-mode} holds for the tools of the
 * installation's registry an agent names; unset, a tool that changes things asks and one that only
 * reads runs.
 */
class ToolPermissionSettingTest {

    private static final ScopeSupplier SCOPE = ScopeSupplier.withHome(new Namespace("test"));

    @TempDir
    Path dataDirectory;

    private final AtomicInteger ran = new AtomicInteger();
    private final Tool clock = Tool.of("clock", "Tells the time.", Schema.object(), arguments -> {
        ran.incrementAndGet();
        return "noon";
    });
    /** The rules of the application's own rule source. */
    private final List<PermissionRule> applicationRules = new ArrayList<>();
    private final Tool deploy = Tool.needingApproval(Tool.of("deploy", "Deploys.", Schema.object(), arguments -> {
        ran.incrementAndGet();
        return "deployed";
    }));

    @Test
    void unset_a_registry_tool_that_only_reads_runs() {
        Turn turn = once("clock");

        assertThat(turn.waitsForAnswer()).isFalse();
        assertThat(ran).hasValue(1);
    }

    @Test
    void unset_a_registry_tool_that_changes_things_waits_for_a_person() {
        Turn turn = once("deploy");

        assertThat(turn.waitsForAnswer()).isTrue();
        assertThat(ran).hasValue(0);
    }

    @Test
    void allowed_a_registry_tool_that_changes_things_runs() {
        Turn turn = once("deploy", "mindconnect.agent.tools.permission-mode=ALLOW");

        assertThat(turn.waitsForAnswer()).isFalse();
        assertThat(ran).hasValue(1);
    }

    @Test
    void denied_under_the_former_key_a_registry_tool_the_agent_names_is_not_offered() {
        CallingModel model = new CallingModel("clock");
        once(model, "mindconnect.agent.tools.unruled=DENY");

        assertThat(model.prompts.getFirst().tools()).extracting(ToolDefinition::name).doesNotContain("clock");
        assertThat(ran).hasValue(0);
    }

    @Test
    void an_ask_of_the_applications_rule_source_beats_its_allow_for_every_tool_and_the_mode_allow() {
        applicationRules.addAll(List.of(PermissionRule.allow(PermissionRule.ANY), PermissionRule.ask("clock")));

        Turn turn = once("clock", "mindconnect.agent.tools.permission-mode=ALLOW");

        assertThat(turn.waitsForAnswer()).isTrue();
        assertThat(ran).hasValue(0);
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    private Turn once(String toolName, String... properties) {
        return once(new CallingModel(toolName), properties);
    }

    /** One turn of an agent that names the model's tool, in a context with {@code properties}. */
    private Turn once(CallingModel model, String... properties) {
        AgentDefinition agent = AgentDefinition.of("operator", "any")
                .withDescription("Operates.")
                .withInstructions("You operate.")
                .withTools(List.of(model.toolName));
        Turn[] ended = new Turn[1];
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory)
                .withPropertyValues(properties)
                .withBean(ScopeSupplier.class, () -> SCOPE)
                .withBean(JsonMapperCustomizer.class, () -> mapper -> mapper.addModule(new JavaTimeModule()))
                // The application's plugin comes after the starter's: its model answers, its tools join the registry's.
                .withBean(Plugin.class, () -> new Plugin() {
                    @Override
                    public String name() {
                        return "test-tools";
                    }

                    @Override
                    public void install(PluginRegistry registry) {
                        registry.provide(ModelGateway.class, () -> model);
                        registry.contribute(ToolProvider.class, ToolProvider.of(clock));
                        registry.contribute(ToolProvider.class, ToolProvider.of(deploy));
                        registry.contribute(PermissionRuleSource.class, session -> applicationRules);
                    }
                })
                .run(context -> {
                    Session session = context.getBean(PluginRegistry.class).get(SessionService.class)
                            .createSession(SessionSpec.of(UserId.of("ada"), agent));
                    TurnService turns = context.getBean(PluginRegistry.class).get(TurnService.class);
                    TurnId id = turns.submit(TurnRequest.text(session.id(), "Go."), TurnListener.NOBODY);
                    long deadline = System.currentTimeMillis() + 10_000;
                    while (!turns.findTurn(id).orElseThrow().status().isFinal()
                            && !turns.findTurn(id).orElseThrow().waitsForAnswer()) {
                        assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(deadline);
                        Thread.sleep(10);
                    }
                    ended[0] = turns.findTurn(id).orElseThrow();
                });
        return ended[0];
    }

    /** Calls one tool in its first round, then answers; keeps what it was offered. */
    private static final class CallingModel implements ModelGateway {
        private final String toolName;
        private final AtomicInteger round = new AtomicInteger();
        private final List<LlmPrompt> prompts = new CopyOnWriteArrayList<>();

        CallingModel(String toolName) {
            this.toolName = toolName;
        }

        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            if (requestId.value().startsWith("session-title")) {
                return LlmAnswer.of(List.of(TurnMessage.assistant("A title")), Usage.of(1, 1));
            }
            prompts.add(prompt);
            TurnMessage answer = round.getAndIncrement() == 0
                    ? TurnMessage.toolCalls(List.of(ToolCall.of("c1", toolName, Map.of())))
                    : TurnMessage.assistant("Done.");
            return LlmAnswer.of(List.of(answer), Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    }
}
