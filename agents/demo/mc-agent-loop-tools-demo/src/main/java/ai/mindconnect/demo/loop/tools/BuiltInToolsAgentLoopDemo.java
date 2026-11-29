package ai.mindconnect.demo.loop.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.builder.AgentLoopBuilder;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * An agent loop with the tools mindconnect ships: {@code toolPlugin} finds them on the classpath
 * ({@code mc-agent-tools}) and lets through the ones named; files and bash work in a fresh temporary
 * directory, which stays for a look.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-loop-tools-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.tools.BuiltInToolsAgentLoopDemo}
 */
public final class BuiltInToolsAgentLoopDemo {

    private BuiltInToolsAgentLoopDemo() {
    }

    public static void main(String[] args) throws IOException {
        Path workspace = Files.createTempDirectory("built-in-tools-demo");
        System.out.println("workspace: " + workspace);

        try (AgentLoop loop = new AgentLoopBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .instructions("You work in a directory of your own. Use the tools, then answer in one sentence.")
                .toolPlugin(workspace, Map.of(), List.of("file_write", "file_read", "bash")::contains)
                .build()) {

            String task = "Write the numbers 1 to 5 to numbers.txt, one per line, then use bash to print the "
                    + "file's line count and the sum of its numbers.";
            System.out.println("> " + task);
            TurnOutcome outcome = loop.start(TurnContext.of(new InMemoryTurnJournal(), BuiltInToolsAgentLoopDemo::print),
                    TurnMessage.user(task));
            System.out.printf("%n[%s]%n", outcome);
        }
    }

    private static void print(TurnStreamEvent event) {
        switch (event) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallStarted call -> System.out.println("  calls " + call.toolName() + " " + call.arguments());
            default -> { }
        }
    }
}
