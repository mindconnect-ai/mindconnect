package ai.mindconnect.shell.demo.app;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** The app shell with the demo modules on the class path; no sign-in, one configured viewer. */
@SpringBootApplication
public class ShellDemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(ShellDemoApplication.class, args);
    }
}
