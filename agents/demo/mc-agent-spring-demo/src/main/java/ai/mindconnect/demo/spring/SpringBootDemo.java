package ai.mindconnect.demo.spring;

import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.domain.SessionSpec;

/**
 * The smallest Spring Boot application with an agent. The reader learns what the starter bundle
 * ({@code mc-agent-starter-bundle}) hands a Spring application — the {@code ManagementRuntime} bean,
 * which acts for whoever the calling thread carries, among others — and the few things the application
 * still says itself: the properties in {@code application.yaml}: no web server, the stores in memory, a
 * data directory outside the working directory, and the model under {@code mindconnect.llm.configs}, its
 * key a reference to {@code OPENAI_API_KEY}; and one tool, a bean with a {@code @ToolMethod}, which the
 * starter puts into the tool registry. The agent, defined in code, names the tool and its model, the
 * config {@code openai}. The runner opens a session, asks one question and prints the answer.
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

    /** The agent's one tool. It only reads the clock, so it runs unasked: in a runner nobody would answer. */
    static class WorldClock {

        @ToolMethod(name = "current_time", description = "The current local time in a time zone, as hours and minutes.")
        String currentTime(@ToolParameter("IANA time zone, such as Australia/Sydney") String zone) {
            return LocalTime.now(ZoneId.of(zone)).truncatedTo(ChronoUnit.MINUTES).toString();
        }
    }

    /** Nothing here wires the tool: the starter offers every {@code @ToolMethod} of a bean as a tool ({@code SpringAgentBeanPlugin}). */
    @Bean
    WorldClock worldClock() {
        return new WorldClock();
    }

    /**
     * The {@code ManagementRuntime} bean acts for whoever the calling thread carries — in a web request
     * the user the server bound; here, where nobody is bound, the system of the application's one
     * namespace, {@code local}.
     */
    @Bean
    CommandLineRunner askOnce(ManagementRuntime runtime) {
        return args -> {
            AgentDefinition assistant = AgentDefinition.of("assistant", "openai")
                    .withDescription("Answers briefly.")
                    .withInstructions("You answer in one sentence.")
                    .withTools("current_time");
            try (ManagedSessionHandle session = runtime.openSession(SessionSpec.of(assistant))) {
                String question = "What time is it in Canberra?";
                System.out.println("> " + question);
                System.out.println(session.ask(question));
            }
        };
    }
}
