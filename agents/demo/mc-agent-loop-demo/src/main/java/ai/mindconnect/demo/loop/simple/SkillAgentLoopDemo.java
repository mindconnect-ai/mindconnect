package ai.mindconnect.demo.loop.simple;

import java.net.URISyntaxException;
import java.nio.file.Path;

import ai.mindconnect.agent.capabilities.adapter.file.DirectorySkillResolver;
import ai.mindconnect.agent.capabilities.service.SkillToolResolver;
import ai.mindconnect.agent.loop.adapter.llm.LlmChatProvider;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.providers.standard.LlmStandardProviders;

/**
 * An agent with skills in a plain Java program: the skills are {@code SKILL.md}
 * files in a directory, the instructions list them, and the agent loads the one
 * the task needs before it answers. Skills are tools plus a line in the
 * instructions, so they are handed over once, like any other tools.
 *
 * <p>Makes paid calls to OpenAI; the key comes from {@link OpenAiKey}.
 */
public final class SkillAgentLoopDemo {

    private static final String DEFAULT_TASK = "Write a commit message for this change: the config loader used "
            + "to throw a NullPointerException when mc.env had no OPENAI_API_KEY line; now it falls back to the "
            + "environment variable.";

    private SkillAgentLoopDemo() {
    }

    public static void main(String[] args) throws URISyntaxException {
        Path skillDirectory = Path.of(SkillAgentLoopDemo.class.getResource("/skills").toURI());
        try (LlmRuntime llm = LlmRuntime.builder()
                .gatewayProvider(LlmStandardProviders.create())
                .configRepository(InMemoryLlmConfigRepository.of(
                        LlmConfig.openAi("openai-mini", "gpt-5.4-mini", OpenAiKey.find())))
                .build()) {
            AgentLoop loop = DefaultAgentLoop.of(new LlmChatProvider(llm.chat(), "openai-mini"),
                    "You are a helpful assistant for a software team.",
                    new SkillToolResolver(new DirectorySkillResolver(skillDirectory)));

            String task = args.length > 0 ? String.join(" ", args) : DEFAULT_TASK;
            System.out.println("> " + task);
            TurnOutcome outcome = loop.start(TurnContext.of(new InMemoryTurnJournal(), SkillAgentLoopDemo::print),
                    TurnMessage.user(task));
            System.out.printf("%n[%s]%n", outcome);
        }
    }

    private static void print(TurnStreamEvent event) {
        switch (event) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallStarted call ->
                    System.out.println("  calls " + call.toolName() + " " + call.arguments());
            case TurnStreamEvent.ToolCallResult result ->
                    System.out.println("  " + result.toolName() + " -> " + result.result().lines().findFirst().orElse("")
                            + " …");
            default -> { }
        }
    }
}
