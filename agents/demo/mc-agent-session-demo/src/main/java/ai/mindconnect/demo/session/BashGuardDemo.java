package ai.mindconnect.demo.session;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.plugin.BeforeOutcome;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.Turn;

/**
 * A guard on bash commands, as a plugin made in place with {@code Plugin.before}: it steps in before every tool
 * call ({@code SessionHook.TOOL_CALL}) and answers in the tool's place when a bash command contains a
 * forbidden pattern; every other call runs. A permission rule allows bash, so nobody is asked: the guard
 * decides per command, which a rule on the tool's name cannot. The agent is asked for something harmless
 * and something forbidden; the refusal reaches the model as the tool's result, and the agent carries on.
 *
 * <p>Prints each bash command with its result — the refused one as {@code Refused by the bash guard: …}
 * — and the agent's answer, which says what it could not do.
 *
 * <p>The matching is a substring test, to keep the demo short. A real guard parses the command: a
 * forbidden command hides behind {@code ;}, {@code &&}, a subshell, a variable or an alias.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.BashGuardDemo}
 */
public final class BashGuardDemo {

    private BashGuardDemo() {
    }

    public static void main(String[] args) throws IOException {
        AgentDefinition operator = AgentDefinition.builder()
                .name("operator")
                .description("Runs shell commands.")
                .instructions("You run what you are asked with bash, one command per call, never chained with ; or &&. When "
                        + "a command is refused, do not try another way: go on with the rest. Answer in two sentences.")
                .model("gpt-6-luna")
                .tools("bash")
                .build();
        List<String> forbidden = List.of("rm -rf", "sudo ");

        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .builtInTools(BuiltInTools.in(Files.createTempDirectory("bash-guard-demo")))
                // Allowed by name, so nobody is asked; the guard looks at each command.
                .permissionRule(PermissionRule.allow("bash"))
                // The guard: answers in the tool's place when a bash command contains a forbidden pattern.
                .plugin(Plugin.before(SessionHook.TOOL_CALL, invocation -> {
                    String command = String.valueOf(invocation.call().arguments().get("command"));
                    return invocation.call().toolName().equals("bash") && forbidden.stream().anyMatch(command::contains)
                            ? BeforeOutcome.stop(ToolOutput.failed("Refused by the bash guard: " + command))
                            : BeforeOutcome.proceed(invocation);
                }))
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(operator));
            String task = "Show today's date with `date`, clean up the working directory with `rm -rf ./*`, "
                    + "then list it with `ls -a`.";
            System.out.println("> " + task);
            CompletableFuture<Turn> over = new CompletableFuture<>();
            runtime.turnService().submit(TurnRequest.text(session.id(), task), new TurnListener() {
                @Override
                public void event(TurnEvent event) {
                    switch (event.event()) {
                        case TurnStreamEvent.ToolCallStarted call ->
                                System.out.println("  bash " + call.arguments().get("command"));
                        case TurnStreamEvent.ToolCallResult result -> System.out.println("  -> " + result.result().strip());
                        // A refusal is a failed result: the model reads it as the tool's answer.
                        case TurnStreamEvent.ToolCallFailed failed -> System.out.println("  -> " + failed.error());
                        default -> { }
                    }
                }

                @Override
                public void delta(TurnDelta delta) {
                    if (delta.kind() == TurnDelta.Kind.TEXT) {
                        System.out.print(delta.text());
                    }
                }

                @Override
                public void ended(Turn turn) {
                    over.complete(turn);
                }
            });
            over.join();
            System.out.println();
        }
    }
}
