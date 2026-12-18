package ai.mindconnect.agent.browsertest;

import java.time.Duration;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;

/**
 * The tools the smoke agents bind, as an application declares its own: one that reads, one that changes
 * something and so asks first, one that takes as long as it is told.
 */
@TestConfiguration(proxyBeanMethods = false)
class SmokeTools {

    static final String ECHO = "smoke_echo";
    static final String CHANGE = "smoke_change";
    static final String WAIT = "smoke_wait";

    @Bean
    Tools smokeToolMethods() {
        return new Tools();
    }

    static final class Tools {

        @ToolMethod(name = ECHO, description = "Says the text back.")
        public String echo(@ToolParameter(name = "text", description = "what to say back") String text) {
            return "echo:" + text;
        }

        @ToolMethod(name = CHANGE, description = "Changes something; asks first.", needsApproval = true)
        public String change(@ToolParameter(name = "text", description = "what to change") String text) {
            return "changed:" + text;
        }

        @ToolMethod(name = WAIT, description = "Waits, as a long-running tool does.")
        public String waitFor(@ToolParameter(name = "millis", description = "how long") String millis)
                throws InterruptedException {
            Thread.sleep(Duration.ofMillis(Long.parseLong(millis)));
            return "waited:" + millis;
        }
    }
}
