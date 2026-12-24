package ai.mindconnect.shell.mindconnect;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** The app shell with mindconnect's chat, agents and LLM configs as its applications. */
@SpringBootApplication
public class MindconnectShellApplication {

    public static void main(String[] args) {
        SpringApplication.run(MindconnectShellApplication.class, args);
    }
}
