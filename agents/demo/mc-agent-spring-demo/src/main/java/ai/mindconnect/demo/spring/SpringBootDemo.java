package ai.mindconnect.demo.spring;

import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;

/**
 * The smallest Spring Boot application with an agent. The reader learns what the starter bundle
 * ({@code mc-agent-starter-bundle}) hands a Spring application — the {@code SessionRuntime} bean, among
 * others — and the few things the application still says itself: the properties in
 * {@code application.yaml} (no web server, the stores in memory, a data directory outside the working
 * directory) and the model. The starter reads no model from properties: models are stored
 * configurations, so the runner saves one through the exported {@code LlmConfigRepository} and the agent,
 * defined in code, names it. Then it opens a session, asks one question and prints the answer.
 *
 * <p>Run with {@code OPENAI_API_KEY} set (paid calls):
 * {@code mvn -q -f agents/demo/mc-agent-spring-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.spring.SpringBootDemo}
 */
@SpringBootApplication
public class SpringBootDemo {

    public static void main(String[] args) {
        // Closed once the runner is done: the application asks once and ends.
        SpringApplication.run(SpringBootDemo.class, args).close();
    }

    @Bean
    CommandLineRunner askOnce(SessionRuntime runtime, LlmConfigRepository llmConfigs) {
        return args -> {
            llmConfigs.save(LlmConfig.builder()
                    .name("openai")
                    .provider(StandardLlmModelProvider.OPENAI)
                    .model("gpt-5.4-mini")
                    .apiKey(System.getenv("OPENAI_API_KEY"))
                    .build());
            AgentDefinition assistant = AgentDefinition.of("assistant", "Answers briefly.", "You answer in one sentence.")
                    .withModel("openai");

            Session session = runtime.openSession(assistant);
            String question = "What is the capital of Australia?";
            System.out.println("> " + question);
            System.out.println(runtime.ask(session, question));
        };
    }
}
