package ai.mindconnect.demo.loop.simple;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.util.List;

import ai.mindconnect.agent.capabilities.service.AskUserTool;
import ai.mindconnect.agent.loop.adapter.llm.LlmChatProvider;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.providers.standard.LlmStandardProviders;

/**
 * A turn that asks the person something: the agent cannot plan a trip without
 * knowing where to, so it asks through the {@code ask_user} tool. The turn
 * ends waiting, the program reads the answer from the console — or takes the
 * first program argument when nobody types, so it also runs unattended — and
 * resumes the same turn with it.
 *
 * <p>Makes paid calls to OpenAI; the key comes from {@link OpenAiKey}.
 */
public final class AskUserAgentLoopDemo {

    private static final String TASK = "Suggest one thing to do this weekend in the city I am going to. "
            + "Ask me which city first.";

    private AskUserAgentLoopDemo() {
    }

    public static void main(String[] args) {
        String unattendedAnswer = args.length > 0 ? String.join(" ", args) : "Lisbon";
        try (LlmRuntime llm = LlmRuntime.builder()
                .gatewayProvider(LlmStandardProviders.create())
                .configRepository(InMemoryLlmConfigRepository.of(
                        LlmConfig.openAi("openai-mini", "gpt-5.4-mini", OpenAiKey.find())))
                .build()) {
            AgentLoop loop = DefaultAgentLoop.of(new LlmChatProvider(llm.chat(), "openai-mini"),
                    "You are a helpful assistant. When you need to know something only the user knows, "
                            + "ask with the ask_user tool, never in your answer.",
                    ToolResolver.of(List.of(new AskUserTool())));

            BufferedReader console = new BufferedReader(new InputStreamReader(System.in));
            System.out.println("> " + TASK);
            TurnContext turn = TurnContext.of(new InMemoryTurnJournal(), AskUserAgentLoopDemo::print);
            TurnOutcome outcome = loop.start(turn, TurnMessage.user(TASK));
            while (outcome.waitsForTools()) {
                InterruptionAnswer[] answer = outcome.interruption().stream()
                        .map(waiting -> reply(waiting, console, unattendedAnswer)).toArray(InterruptionAnswer[]::new);
                outcome = loop.resume(turn, answer);
            }
            System.out.println("\n[" + outcome + "]");
        }
    }

    /** What the person types; the unattended answer when there is no input. */
    private static InterruptionAnswer reply(Interruption question, BufferedReader console, String unattendedAnswer) {
        System.out.print("? " + question.details().get(AskUserTool.QUESTION) + " ");
        System.out.flush();
        try {
            String typed = console.ready() ? console.readLine() : null;
            String said = typed == null || typed.isBlank() ? unattendedAnswer : typed.strip();
            System.out.println(typed == null ? said + "  (unattended)" : "");
            return InterruptionAnswer.text(question.id(), said);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void print(TurnStreamEvent event) {
        switch (event) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallStarted call ->
                    System.out.println("  calls " + call.toolName() + " " + call.arguments());
            case TurnStreamEvent.ToolCallResult result ->
                    System.out.println("  " + result.toolName() + " -> " + result.result());
            default -> { }
        }
    }
}
