package ai.mindconnect.agent.management.builder;

import ai.mindconnect.agent.session.domain.TurnRequest;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.agent.scope.Scope;

/** A stored agent asked for its answer as a Java value, on files: the answer is kept as the turn's JSON text. */
@Timeout(30)
class StoredAgentTypedAskTest {

    private static final UserId ADA = UserId.of("ada");

    enum Verdict { PAID, OPEN }

    record Invoice(String supplier, Verdict verdict) { }

    @TempDir
    Path data;

    private final ScriptedModel model = new ScriptedModel();

    private final Tool searchInvoices = Tool.of("search_invoices", "Searches the invoices.",
            Schema.object().prop("query", Schema.string()).require("query"), arguments -> "Nordlicht: paid");

    private ManagementRuntime runtime() {
        return new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data).tool(searchInvoices)
                .without(SessionTitleGeneratorPlugin.class).build();
    }

    @Test
    void the_answer_comes_back_as_the_value_and_stays_on_files_as_json() {
        Map<String, Object> given = new LinkedHashMap<>();
        given.put("supplier", "Nordlicht");
        given.put("verdict", "PAID");
        model.callTool("search_invoices", Map.of("query", "Nordlicht")).callTool(TurnHistory.ANSWER_TOOL, given);
        ManagedSession session;

        try (ManagementRuntime runtime = runtime()) {
            ManagedAgent clerk = runtime.in(Scope.local()).agentManagement().create(ManagedAgent.of(AgentDefinition.of("clerk", "any")
                    .withDescription("Finds invoices.")
                    .withInstructions("Answer from the invoices.")
                    .withTools("search_invoices")));
            session = runtime.in(Scope.local()).sessionManagement().createSession(runtime.in(Scope.local()).sessionManagement().specOn(ADA, clerk.id()));

            Invoice invoice = SessionRuntimeUnderneath.of(runtime)
                    .turnService().run(TurnRequest.text(session.id(), "Did we pay Nordlicht?").withAnswerType(Invoice.class))
                    .answer(Invoice.class);

            assertThat(invoice).isEqualTo(new Invoice("Nordlicht", Verdict.PAID));
        }
        try (ManagementRuntime restarted = runtime()) {
            List<TurnMessage> messages = SessionRuntimeUnderneath.of(restarted).sessionService().getMessages(session.id());

            assertThat(messages.getLast().text()).isEqualTo("{\"supplier\":\"Nordlicht\",\"verdict\":\"PAID\"}");
            assertThat(messages.getFirst().metadata()).containsKey(TurnHistory.ANSWER_SCHEMA);
        }
    }

    @Test
    void a_turn_that_does_not_give_the_answer_is_thrown_as_failed() {
        model.answer("Paid, I think.").answer("Paid.");

        try (ManagementRuntime runtime = runtime()) {
            ManagedAgent clerk = runtime.in(Scope.local()).agentManagement().create(ManagedAgent.of(AgentDefinition.of("clerk", "any")
                    .withDescription("Finds invoices.")
                    .withInstructions("Answer from the invoices.")));
            ManagedSession session = runtime.in(Scope.local()).sessionManagement().createSession(runtime.in(Scope.local()).sessionManagement().specOn(ADA, clerk.id()));

            TurnFailedException failed = catchThrowableOfType(TurnFailedException.class,
                    () -> SessionRuntimeUnderneath.of(runtime)
                            .turnService().run(TurnRequest.text(session.id(), "Did we pay Nordlicht?").withAnswerType(Invoice.class))
                            .answer(Invoice.class));

            assertThat(failed.failure().kind()).isEqualTo(TurnFailure.Kind.ANSWER_NOT_GIVEN);
        }
    }
}
