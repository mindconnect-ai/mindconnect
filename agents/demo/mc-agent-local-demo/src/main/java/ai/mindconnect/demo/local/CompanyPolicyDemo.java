package ai.mindconnect.demo.local;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.local.LocalSessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.ModelCall;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.plugin.BeforeOutcome;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Company rules a developer cannot loosen, in a harness built on {@code LocalSessionRuntimeBuilder}.
 * The permission rules of the user's {@code settings.json} are checked before the rules given in code
 * ({@code permissionRule(...)}), so a developer's {@code allow} beats a company's {@code deny} given
 * there. The reader learns the shipped way around that: the company's own plugin enforces the company's
 * rules at the tool hooks, where no settings file is asked — it takes a forbidden tool out of what the
 * model is offered ({@code SessionHook.TOOL_OFFER}) and refuses or asks at every call
 * ({@code SessionHook.TOOL_CALL}). Its hook for calls runs after the permission plugin's, so whatever the
 * settings files allow, the company's {@code ask} still asks, also after the developer answered
 * "allow always".
 *
 * <p>The company file, here written into a temporary directory and made read-only, stands for a file the
 * company distributes: it forbids {@code bash} and makes {@code file_write} ask. The developer's home
 * {@code settings.json} allows both. The demo prints the two files, the tools the model is offered on
 * each round (without {@code bash}), the approval {@code file_write} still waits for — answered yes by
 * the demo — and the agent's answer.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-local-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.local.CompanyPolicyDemo}
 */
public final class CompanyPolicyDemo {

    private CompanyPolicyDemo() {
    }

    /** The company's rules, enforced at the tool hooks: what they say holds whatever the settings files say. */
    static final class CompanyPolicy implements Plugin {

        private final List<PermissionRule> rules = new ArrayList<>();

        /** Reads the {@code deny} and {@code ask} lists of a file shaped like {@code settings.json}. */
        CompanyPolicy(Path file) throws IOException {
            JsonNode permissions = new JsonMapperFactory(List.of()).create().readTree(file.toFile()).path("permissions");
            permissions.path("deny").forEach(tool -> rules.add(PermissionRule.deny(tool.asText())));
            permissions.path("ask").forEach(tool -> rules.add(PermissionRule.ask(tool.asText())));
        }

        @Override
        public String name() {
            return "company-policy";
        }

        @Override
        public void install(PluginRegistry registry) {
            registry.after(SessionHook.TOOL_OFFER, (context, tools) -> tools.stream()
                    .filter(tool -> effect(tool.name()) != PermissionEffect.DENY).toList());
            registry.before(SessionHook.TOOL_CALL, invocation -> {
                String tool = invocation.call().toolName();
                return switch (effect(tool)) {
                    case DENY -> BeforeOutcome.stop(ToolOutput.failed(tool + " is forbidden by company policy"));
                    // Asked anew on every call: an answer "allow always" is kept by the settings files, not here.
                    case ASK -> invocation.answer().isEmpty()
                            ? BeforeOutcome.stop(ToolOutput.interrupt(Interruption.TOOL_APPROVAL,
                                    Map.of("tool", tool, "arguments", invocation.call().arguments())))
                            : invocation.answer().get().approved()
                                    ? BeforeOutcome.proceed(invocation)
                                    : BeforeOutcome.stop(ToolOutput.failed("The user did not approve this call."));
                    case ALLOW -> BeforeOutcome.proceed(invocation);
                };
            });
        }

        /** {@code ALLOW} for a tool the company says nothing about: then the other rules decide. */
        private PermissionEffect effect(String tool) {
            return PermissionRule.effectOf(rules, tool, Optional.of(PermissionEffect.ALLOW), () -> false);
        }
    }

    public static void main(String[] args) throws IOException {
        Path companyFile = Files.createTempDirectory("company").resolve("company-policy.json");
        Files.writeString(companyFile, """
                {"permissions": {"deny": ["bash"], "ask": ["file_write"]}}""");
        companyFile.toFile().setReadOnly();
        Path home = Files.createTempDirectory("home");
        Files.writeString(home.resolve("settings.json"), """
                {"permissions": {"allow": ["bash", "file_write"]}}""");
        System.out.println("company " + Files.readString(companyFile));
        System.out.println("home    " + Files.readString(home.resolve("settings.json")));

        AgentDefinition coder = AgentDefinition.of("coder", "Writes files and runs commands.",
                "You work in the project with your tools. Answer in one sentence.")
                .withTools(List.of("file_write", "file_read", "bash"));

        try (SessionRuntime runtime = new LocalSessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .home(home)
                .plugin(new CompanyPolicy(companyFile))
                // Only to show what the model is offered on each round of the turn.
                .plugin(Plugin.before(SessionHook.MODEL_CALL, call -> {
                    if (ModelCall.TURN.equals(call.purpose())) {
                        System.out.println("  offered: " + call.prompt().tool().stream().map(ToolDefinition::name).toList());
                    }
                    return BeforeOutcome.proceed(call);
                }))
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(coder)
                    .inDirectory(Files.createTempDirectory("project")));
            String task = "Write notes.txt containing 'hello', then show it with `cat notes.txt` in bash.";
            System.out.println("> " + task);
            Turn turn = runtime.start(session.id(), task, CompanyPolicyDemo::print);
            while (turn.waitsForAnswer()) {
                List<InterruptionAnswer> answers = new ArrayList<>();
                for (Interruption waiting : turn.interruptions()) {
                    System.out.println("  asks: " + waiting.call().toolName() + " " + waiting.call().arguments()
                            + " -> yes (answered by the demo)");
                    answers.add(InterruptionAnswer.approve(waiting.id()));
                }
                turn = runtime.resume(turn.id(), answers, CompanyPolicyDemo::print);
            }
            System.out.printf("%n[%s]%n", turn.status());
        }
    }

    private static void print(SessionEvent event) {
        switch (event.typed()) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallResult result -> System.out.println("  " + result.toolName() + " -> " + result.result().strip());
            case TurnStreamEvent.ToolCallFailed failed -> System.out.println("  " + failed.toolName() + " failed: " + failed.error());
            default -> { }
        }
    }
}
