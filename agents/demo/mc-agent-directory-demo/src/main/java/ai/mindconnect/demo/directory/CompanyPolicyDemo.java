package ai.mindconnect.demo.directory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.directory.SettingsFilePlugin;
import ai.mindconnect.agent.session.directory.builder.DirectorySessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.ModelCall;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.hook.BeforeOutcome;

/**
 * Company rules a developer cannot loosen, in a harness built on {@code DirectorySessionRuntimeBuilder}.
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
 * {@code mvn -q -f agents/demo/mc-agent-directory-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.directory.CompanyPolicyDemo}
 */
public final class CompanyPolicyDemo {

    private CompanyPolicyDemo() {
    }

    /** The company's rules, from a file shaped like {@code settings.json}, weighed with those of the settings files. */
    static Plugin companyPolicy(Path file) {
        List<PermissionRule> rules = SettingsFilePlugin.permissionRules(file);
        return Plugin.of("company-policy", registry -> registry.contribute(PermissionRuleSource.class, (user, directories) -> rules));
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

        AgentDefinition coder = AgentDefinition.of("coder", "gpt-6-luna")
                .withDescription("Writes files and runs commands.")
                .withInstructions("You work in the project with your tools. Answer in one sentence.")
                .withTools("file_write", "file_read", "bash");

        try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder()
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
                .home(home)
                .plugin(companyPolicy(companyFile))
                // Only to show what the model is offered on each round of the turn.
                .plugin(Plugin.before(SessionHook.MODEL_CALL, call -> {
                    if (ModelCall.TURN.equals(call.purpose())) {
                        System.out.println("  offered: " + call.prompt().tools().stream().map(ToolDefinition::name).toList());
                    }
                    return BeforeOutcome.proceed(call);
                }))
                .build();
             SessionHandle session = runtime.openSession(SessionSpec.of(coder)
                     .inDirectory(Files.createTempDirectory("project")))) {
            turn(session, "Write notes.txt containing 'hello', then show it with `cat notes.txt` in bash.");
            turn(session, "Append ' again' to notes.txt.");
        }
    }

    /** One turn; every approval it waits for is answered "allow always", which holds for nothing here. */
    private static void turn(SessionHandle session, String task) {
        System.out.println("> " + task);
        CompletableFuture<Turn> over = new CompletableFuture<>();
        session.submit(SessionTurnRequest.text(task), new TurnListener() {
            @Override
            public void onEvent(TurnEvent event) {
                print(event);
            }

            @Override
            public void onDelta(TurnDelta delta) {
                if (delta.kind() == TurnDelta.Kind.TEXT) {
                    System.out.print(delta.text());
                }
            }

            // Told after everything the turn said up to its stop; the answers set it going again.
            @Override
            public void onWaiting(Turn turn) {
                List<InterruptionAnswer> answers = new ArrayList<>();
                for (Interruption waiting : turn.interruptions()) {
                    System.out.println("  asks: " + waiting.call().toolName() + " " + waiting.runsWith()
                            + " -> allow always (answered by the demo)");
                    answers.add(InterruptionAnswer.approveForSession(waiting.id()));
                }
                session.submitResume(answers);
            }

            @Override
            public void onEnded(Turn turn) {
                over.complete(turn);
            }
        });
        System.out.printf("%n[%s]%n", over.join().status());
    }

    private static void print(TurnEvent event) {
        switch (event.event()) {
            case TurnStreamEvent.ToolCallResult result -> System.out.println("  " + result.toolName() + " -> " + result.result().strip());
            case TurnStreamEvent.ToolCallFailed failed -> System.out.println("  " + failed.toolName() + " failed: " + failed.error());
            default -> { }
        }
    }
}
