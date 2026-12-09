package ai.mindconnect.demo.loop;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.builder.AgentLoopBuilder;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * One tool, two uses, on a bare loop: the agent's bindings show the one search tool {@code search_archive}
 * as {@code search_contracts} and {@code search_invoices}, each with the collection fixed in advance, so the
 * model never sees {@code collection} and the tool gets it all the same. The archive prints each search
 * with the arguments it got. The same agent runs unchanged in a session or an installation.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.ToolBindingAgentLoopDemo}
 */
public final class ToolBindingAgentLoopDemo {

    private static final Map<String, List<String>> ARCHIVE = Map.of(
            "contracts", List.of("Lease of the Bremen office with Hafenbau GmbH, ends 31 March 2027."),
            "invoices", List.of("2025: Nordlicht, 48 vacuum flasks, EUR 1,920."));

    private ToolBindingAgentLoopDemo() {
    }

    @ToolMethod(name = "search_archive", description = "Searches one collection of the archive.")
    static String searchArchive(@ToolParameter("contracts or invoices") String collection,
                                @ToolParameter("what to look for") String query) {
        System.out.printf("[archive] search_archive(collection=%s, query=%s)%n", collection, query);
        return String.join("\n", ARCHIVE.getOrDefault(collection, List.of("Nothing found.")));
    }

    public static void main(String[] args) {
        AgentDefinition clerk = AgentDefinition.builder()
                .name("clerk")
                .description("Finds contracts and invoices.")
                .instructions("Answer from what the searches return, in one sentence.")
                .model("gpt-6-luna")
                .toolBindings(
                        ToolBinding.of("search_contracts").forTool("search_archive")
                                .withFixedParameter("collection", "contracts")
                                .withDescription("Searches the company's contracts."),
                        ToolBinding.of("search_invoices").forTool("search_archive")
                                .withFixedParameter("collection", "invoices"))
                .build();
        try (AgentLoop loop = new AgentLoopBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .turnAgent(clerk)
                .tool(MethodTool.of(ToolBindingAgentLoopDemo::searchArchive))
                .build()) {
            System.out.println(loop.ask(new InMemoryTurnJournal(),
                    "When does the office lease end, and what did we pay Nordlicht in 2025?"));
        }
    }
}
