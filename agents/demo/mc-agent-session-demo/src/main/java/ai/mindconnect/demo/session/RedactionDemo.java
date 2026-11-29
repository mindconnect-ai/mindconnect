package ai.mindconnect.demo.session;

import java.util.List;

import ai.mindconnect.agent.loop.adapter.annotation.MethodToolResolver;
import ai.mindconnect.agent.loop.adapter.annotation.ToolMethod;
import ai.mindconnect.agent.loop.adapter.annotation.ToolParameter;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;

/**
 * Personal data kept from the model by a plugin of one's own, {@link RedactionPlugin}: the model reads
 * placeholders for the user's name, e-mail address and phone number, while the tool it calls, the
 * session and the user see the originals. The demo prints what the tool received, what the model was
 * sent of the user's message, and the answer the user sees.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.RedactionDemo}
 */
public final class RedactionDemo {

    private RedactionDemo() {
    }

    /** The tool sees what the user wrote, not the placeholders. */
    static final class Mailer {

        @ToolMethod("Sends a confirmation e-mail.")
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
                        .model("gpt-5.4-mini")
                        .apiKey(System.getenv("OPENAI_API_KEY"))
                        .build())
                .toolResolver(MethodToolResolver.of(new Mailer()))
                .plugin(redaction)
                .without(SessionTitleGeneratorPlugin.class)   // the title is asked past the hook, unredacted
                .build()) {
            Session session = runtime.openSession(AgentDefinition.of("assistant", "Confirms contact details.",
                    "Send the confirmation, then confirm the user's name, e-mail and phone in two lines. "
                            + "Keep placeholders in square brackets exactly as written.")
                    .withTool("send_confirmation"));

            String message = "I am Ada Lovelace, e-mail ada@example.com, phone +44 20 7946 0018. Please confirm.";
            System.out.println("user wrote:     " + message);
            String answer = runtime.ask(session, message);
            System.out.println("model was sent: " + redaction.lastUserMessage());
            System.out.println("user sees:\n" + answer);
        }
    }
}
