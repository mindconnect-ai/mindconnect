package ai.mindconnect.demo.management;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;

/**
 * One tool, two uses. The archive has one search tool, {@code search_archive}, with a {@code collection}
 * parameter. A stored agent gets it twice, each time under a name of its own and with the collection fixed
 * in advance: {@code search_contracts} searches the contracts and has a description of its own,
 * {@code search_invoices} searches the invoices and makes the optional {@code year} required. The model
 * never sees {@code collection} and cannot set it; the tool gets it all the same.
 *
 * <p>Prints the tools the model is offered — names, descriptions, parameters — and each search the archive
 * runs with the arguments it got, then the answer.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.ToolBindingDemo}
 */
public final class ToolBindingDemo {

    static final UserId ADA = UserId.of("ada");
    static final AgentDefinition CLERK = AgentDefinition.of("clerk", "gpt-6-luna")
            .withDescription("Finds contracts and invoices.")
            .withInstructions("Answer from what the searches return, in one sentence.")
            .withToolBindings(
                    ToolBinding.of("search_contracts").forTool("search_archive")
                            .withFixedParameter("collection", "contracts")
                            .withDescription("Searches the company's contracts."),
                    ToolBinding.of("search_invoices").forTool("search_archive")
                            .withFixedParameter("collection", "invoices")
                            .withRequiredParameter("year"));
    static final String QUESTION = "When does the office lease end, and what did we pay Nordlicht in 2025?";

    private static final Map<String, List<String>> ARCHIVE = Map.of(
            "contracts", List.of("Lease of the Bremen office with Hafenbau GmbH, ends 31 March 2027."),
            "invoices", List.of("2025: Nordlicht, 48 vacuum flasks, EUR 1,920.", "2024: Nordlicht, 20 flasks, EUR 800."));

    private ToolBindingDemo() {
    }

    /** The one tool behind both names: the entries of a collection, of a year where one is given. */
    @ToolMethod(name = "search_archive", description = "Searches one collection of the archive.")
    static String searchArchive(@ToolParameter("contracts or invoices") String collection,
                                @ToolParameter("what to look for") String query,
                                @ToolParameter("only entries of this year") Optional<String> year) {
        System.out.printf("[archive] search_archive(collection=%s, query=%s, year=%s)%n", collection, query,
                year.orElse("-"));
        return ARCHIVE.getOrDefault(collection, List.of()).stream()
                .filter(entry -> year.map(entry::startsWith).orElse(true))
                .reduce((one, other) -> one + "\n" + other).orElse("Nothing found.");
    }

    public static void main(String[] args) throws IOException {
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
                .dataDirectory(Files.createTempDirectory("tool-binding-demo"))
                .tool(MethodTool.of(ToolBindingDemo::searchArchive))
                .plugin(offeredTools())
                .build()) {
            System.out.println(run(runtime));
        }
    }

    /** The demo on a runtime given to it: {@link #main} gives it one on a real model, the test one on a scripted model. */
    static String run(LocalManagementRuntime runtime) {
        ManagementRuntime ada = runtime.in(Scope.of(Namespace.DEFAULT, ADA));
        ManagedAgent clerk = ada.agentManagement().create(ManagedAgent.of(CLERK));
        try (ManagedSessionHandle session = ada.openSession(clerk.id())) {
            System.out.println("> " + QUESTION);
            return session.ask(QUESTION);
        }
    }

    /** Prints what the model is offered before each of its calls: the tools as the agent's bindings made them. */
    static Plugin offeredTools() {
        return Plugin.after(SessionHook.TOOL_OFFER, (context, tools) -> {
            tools.forEach(tool -> System.out.printf("[offered] %s: %s %s%n", tool.name(), tool.description(),
                    tool.parametersSchema()));
            return tools;
        });
    }
}
