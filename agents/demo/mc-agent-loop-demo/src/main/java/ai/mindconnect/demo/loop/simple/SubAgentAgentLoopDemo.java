package ai.mindconnect.demo.loop.simple;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.capabilities.adapter.file.DirectoryAgentResolver;
import ai.mindconnect.agent.capabilities.port.out.AgentResolver;
import ai.mindconnect.agent.capabilities.service.LoopAgentRunner;
import ai.mindconnect.agent.capabilities.service.SubAgentToolResolver;
import ai.mindconnect.agent.loop.adapter.llm.LlmChatProvider;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.AgentRunner;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmConfigRepository;
import ai.mindconnect.llm.gateway.LlmRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.providers.standard.LlmStandardProviders;

/**
 * An agent that hands a task to another: the sub-agents are Markdown files in
 * a directory, the main agent gets the tools to hand one a task, and each
 * sub-agent runs as a loop of its own — with the instructions of its file and
 * the tools its file names — whose answer comes back as the call's result.
 *
 * <p>Makes paid calls to OpenAI; the key comes from {@link OpenAiKey}.
 */
public final class SubAgentAgentLoopDemo {

    private static final String TASK = "What time is it in Tokyo and in Lisbon right now? Ask the time-keeper.";

    private SubAgentAgentLoopDemo() {
    }

    public static void main(String[] args) throws URISyntaxException {
        Path agentDirectory = Path.of(SubAgentAgentLoopDemo.class.getResource("/agents").toURI());
        try (LlmRuntime llm = LlmRuntime.builder()
                .gatewayProvider(LlmStandardProviders.create())
                .configRepository(InMemoryLlmConfigRepository.of(
                        LlmConfig.openAi("openai-mini", "gpt-5.4-mini", OpenAiKey.find())))
                .build()) {
            LlmChatProvider model = new LlmChatProvider(llm.chat(), "openai-mini");
            List<Tool> tools = List.of(currentTime());
            AgentResolver agents = new DirectoryAgentResolver(agentDirectory);
            AgentRunner runner = new LoopAgentRunner(agents, agent -> DefaultAgentLoop.of(model, agent.instructions(),
                    ToolResolver.of(tools.stream().filter(tool -> agent.uses(tool.definition().name())).toList())),
                    InMemoryTurnJournal::new);
            AgentLoop loop = DefaultAgentLoop.of(model, "You are a helpful assistant. Hand what an agent knows "
                    + "better to that agent.", new SubAgentToolResolver(agents), runner);

            String task = args.length > 0 ? String.join(" ", args) : TASK;
            System.out.println("> " + task);
            TurnOutcome outcome = loop.start(TurnContext.of(new InMemoryTurnJournal(), SubAgentAgentLoopDemo::print),
                    TurnMessage.user(task));
            System.out.printf("%n[%s]%n", outcome);
        }
    }

    private static Tool currentTime() {
        ToolDefinition definition = new ToolDefinition("current_time", "The current local time in a time zone.",
                Map.of("type", "object",
                        "properties", Map.of("zone", Map.of("type", "string",
                                "description", "IANA time zone, such as Europe/Paris")),
                        "required", List.of("zone")));
        return Tool.of(definition, arguments -> ZonedDateTime.now(ZoneId.of((String) arguments.get("zone")))
                .format(DateTimeFormatter.RFC_1123_DATE_TIME));
    }

    private static void print(TurnStreamEvent event) {
        switch (event) {
            case TurnStreamEvent.TextDelta delta -> System.out.print(delta.text());
            case TurnStreamEvent.ToolCallStarted call ->
                    System.out.println("  calls " + call.toolName() + " " + call.arguments());
            case TurnStreamEvent.ToolCallResult result ->
                    System.out.println("  " + result.toolName() + " -> " + result.result().replace('\n', ' '));
            default -> { }
        }
    }
}
