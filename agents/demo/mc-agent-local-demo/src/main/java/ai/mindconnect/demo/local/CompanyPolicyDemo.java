package ai.mindconnect.demo.local;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;

import ai.mindconnect.agent.local.LocalSessionRuntimeBuilder;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.ModelCall;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.plugin.BeforeOutcome;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Company rules a developer cannot loosen, in a harness built on {@code LocalSessionRuntimeBuilder}.
 * The company's plugin contributes one {@link PermissionRuleSource}. Of the rules of every source that
 * cover a tool the strongest holds — deny beats ask every time beats ask beats allow — so the developer's
 * {@code allow} in their {@code settings.json} cannot loosen the company's deny or ask, whichever source
 * comes first.
 *
 * <p>The company file, here written into a temporary directory and made read-only, stands for a file the
 * company distributes: it forbids {@code bash} and makes {@code file_write} ask every time — no "allow
 * always" counts for it. The developer's home {@code settings.json} allows both. The demo prints the two
 * files, the tools the model is offered on each round (without {@code bash}), the approvals
 * {@code file_write} waits for — the first answered "allow always" by the demo — and the agent's answers;
 * the second turn asks again.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-local-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.local.CompanyPolicyDemo}
 */
public final class CompanyPolicyDemo {

    private CompanyPolicyDemo() {
    }

    /** The company's rules, weighed with those of the settings files. */
    static final class CompanyPolicy implements Plugin {

        private final List<PermissionRule> rules = new ArrayList<>();

        /** Reads the {@code deny} and {@code askEveryTime} lists of a file shaped like {@code settings.json}. */
        CompanyPolicy(Path file) throws IOException {
            JsonNode permissions = new JsonMapperFactory(List.of()).create().readTree(file.toFile()).path("permissions");
            permissions.path("deny").forEach(tool -> rules.add(PermissionRule.deny(tool.asText())));
            permissions.path("askEveryTime").forEach(tool -> rules.add(PermissionRule.askEveryTime(tool.asText())));
        }

        @Override
        public String name() {
            return "company-policy";
        }

        @Override
        public void install(PluginRegistry registry) {
            registry.contribute(PermissionRuleSource.class, session -> rules);
        }
    }

    public static void main(String[] args) throws IOException {
        Path companyFile = Files.createTempDirectory("company").resolve("company-policy.json");
        Files.writeString(companyFile, """
                {"permissions": {"deny": ["bash"], "askEveryTime": ["file_write"]}}""");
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
                        .model("gpt-6-luna")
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
            turn(runtime, session, "Write notes.txt containing 'hello', then show it with `cat notes.txt` in bash.");
            turn(runtime, session, "Append ' again' to notes.txt.");
        }
    }

    /** One turn; every approval it waits for is answered "allow always", which holds for nothing here. */
    private static void turn(SessionRuntime runtime, Session session, String task) {
        System.out.println("> " + task);
        Turn turn = runtime.start(session.id(), task, CompanyPolicyDemo::print);
        while (turn.waitsForAnswer()) {
            List<InterruptionAnswer> answers = new ArrayList<>();
            for (Interruption waiting : turn.interruptions()) {
                System.out.println("  asks: " + waiting.call().toolName() + " " + waiting.call().arguments()
                        + " -> allow always (answered by the demo)");
                answers.add(InterruptionAnswer.approveAlways(waiting.id()));
            }
            turn = runtime.resume(turn.id(), answers, CompanyPolicyDemo::print);
        }
        System.out.printf("%n[%s]%n", turn.status());
    }

    private static void print(SessionEvent event) {
        switch (event.event()) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallResult result -> System.out.println("  " + result.toolName() + " -> " + result.result().strip());
            case TurnStreamEvent.ToolCallFailed failed -> System.out.println("  " + failed.toolName() + " failed: " + failed.error());
            default -> { }
        }
    }
}
