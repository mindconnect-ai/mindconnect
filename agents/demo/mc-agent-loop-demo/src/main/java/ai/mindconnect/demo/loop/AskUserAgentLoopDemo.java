package ai.mindconnect.demo.loop;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.builder.AgentLoopBuilder;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.tool.AskUserTool;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * A turn that asks the person something: the agent cannot answer without knowing the city, so it asks
 * through the {@code ask_user} tool. The turn ends waiting, the program reads the answer from
 * {@code System.in} and resumes the same turn with it: the question is a message of the journal,
 * the answer is written onto it and is the call's result.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls), answering at the prompt:
 * {@code mvn -q -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.AskUserAgentLoopDemo}
 */
public final class AskUserAgentLoopDemo {

    private AskUserAgentLoopDemo() {
    }

    public static void main(String[] args) throws IOException {
        try (AgentLoop loop = new AgentLoopBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .instructions("When you need to know something only the user knows, ask with the ask_user tool, "
                        + "never in your answer.")
                .tool(new AskUserTool())
                .build()) {

            BufferedReader console = new BufferedReader(new InputStreamReader(System.in));
            String task = "In which country is the city I live in? Ask me for the city first. Answer in one sentence.";
            System.out.println("> " + task);
            TurnContext turn = TurnContext.of(new InMemoryTurnJournal(), event -> {
                if (event instanceof TurnStreamEvent.TextDelta delta) System.out.print(delta.text());
            });
            TurnOutcome outcome = loop.run(turn, TurnMessage.user(task));
            while (outcome.waitsForAnswer()) {
                List<InterruptionAnswer> answers = new ArrayList<>();
                for (Interruption question : outcome.interruptions()) {
                    System.out.println("? " + question.question().orElseThrow());
                    answers.add(InterruptionAnswer.text(question.id(), console.readLine()));
                }
                outcome = loop.resume(turn, answers);
            }
            System.out.printf("%n[%s]%n", outcome.status());
        }
    }
}
