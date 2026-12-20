package ai.mindconnect.agent.cli;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

/**
 * The terminal client. The agent runtime comes from
 * {@code mc-agent-starter-session}, on files, without an encryption key —
 * a personal tool on a personal machine keeps its credentials plain.
 */
@SpringBootApplication
@Import(CliConfig.class)
public class AgentCliApplication {

    /**
     * The log goes to a file, so that a chat is not interleaved with it; a failure that ends the
     * program is the one thing the terminal has to say itself.
     */
    public static void main(String[] args) {
        // A locale without an encoding (POSIX, as in a container) leaves the JVM writing ASCII, and
        // every other character of a chat as "?". ASCII cannot show them anyway; UTF-8 can.
        if (StandardCharsets.US_ASCII.equals(System.out.charset())) {
            System.setOut(new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8));
        }
        try {
            SpringApplication.run(AgentCliApplication.class, args);
        } catch (RuntimeException e) {
            System.err.println("The CLI stopped: " + rootCause(e));
            System.err.println("Details: logs/agent-cli.log in the home ($MC_HOME, else ~/.mindconnect)");
            System.exit(1);
        }
    }

    private static Throwable rootCause(Throwable failure) {
        Throwable cause = failure;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }
}
