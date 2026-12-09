package ai.mindconnect.demo.session;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.Turn;

/**
 * Personal data kept from the model by a plugin of one's own, {@link RedactionPlugin}: the model reads
 * placeholders for the user's name, login, e-mail address and phone number, while the tool it calls,
 * the session and the user see the originals — also in the answer streamed piece by piece, and in the
 * session title, which is asked through the same hook. The demo prints what the tool received, what the
 * model was sent of the user's message, the answer the user sees, a second answer as it streams, and
 * what the session stored.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.RedactionDemo}
 */
public final class RedactionDemo {

    private RedactionDemo() {
    }

    /** The tool sees what the user wrote, not the placeholders. */
    static final class Mailer {

        @ToolMethod(name = "send_confirmation", description = "Sends a confirmation e-mail.")
        String sendConfirmation(@ToolParameter("the e-mail address") String address) {
            System.out.println("tool received:  " + address);
            return "confirmation sent to " + address;
        }
    }

    public static void main(String[] args) {
        RedactionPlugin redaction = new RedactionPlugin(List.of("Ada Lovelace"));
        try (SessionRuntime runtime = new SessionRuntimeBuilder()
                .model(LlmConfig.builder()
                        .provider(StandardLlmModelProvider.OPENAI)
                        .model("gpt-6-luna")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .tool(MethodTool.of(new Mailer()::sendConfirmation))
                .plugin(redaction)
                .build()) {
            // The session's owner is kept from the model too: her login is a name the plugin was not given.
            Session session = runtime.sessionService().open(SessionSpec.of(UserId.of("alovelace"),
                    AgentDefinition.builder()
                            .name("assistant")
                            .description("Confirms contact details.")
                            .instructions("Send the confirmation, then confirm the user's name, login, e-mail and phone in two lines. "
                                    + "Keep placeholders in square brackets exactly as written.")
                            .model("gpt-6-luna")
                            .tools("send_confirmation")
                            .build()));

            String message = "I am Ada Lovelace, login alovelace, e-mail ada@example.com, phone +44 20 7946 0018. "
                    + "Please confirm.";
            System.out.println("user wrote:     " + message);
            String answer = runtime.turnService().ask(session.id(), message);
            System.out.println("model was sent: " + redaction.lastUserMessage());
            System.out.println("user sees:\n" + answer);

            // Streamed, the pieces carry the originals too: a placeholder split across two pieces is held
            // back until it is complete.
            String again = "Repeat my e-mail address and phone number, each on a line of its own.";
            System.out.println("\nuser wrote:     " + again);
            System.out.println("user sees, as it streams:");
            CompletableFuture<Turn> over = new CompletableFuture<>();
            runtime.turnService().submit(TurnRequest.text(session.id(), again), new TurnListener() {
                @Override
                public void event(TurnEvent event) {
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
            System.out.println("\nmodel was sent: " + redaction.lastUserMessage());

            System.out.println("\nstored in the session:");
            for (TurnMessage stored : runtime.sessionService().getMessages(session.id())) {
                // A tool call stores its calls rather than text; the dispatch marker stores nothing to show.
                String shown = stored.toolCalls().isEmpty() ? stored.text() : stored.toolCalls().stream()
                        .map(call -> call.toolName() + " " + call.arguments()).toList().toString();
                if (!shown.isEmpty()) {
                    System.out.println("  " + stored.type() + ": " + shown);
                }
            }
        }
    }
}
