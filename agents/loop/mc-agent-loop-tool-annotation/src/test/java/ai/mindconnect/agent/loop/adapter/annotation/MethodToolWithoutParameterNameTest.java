package ai.mindconnect.agent.loop.adapter.annotation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;

/** A method reference to a class compiled without {@code -parameters}, as this source folder is. */
class MethodToolWithoutParameterNameTest {

    static class Clock {
        @ToolMethod("The current local time in a time zone.")
        String currentTime(String zone) {
            return zone;
        }

        @ToolMethod(name = "local_time", description = "The local time in a time zone.")
        String localTime(@ToolParameter(name = "zone", description = "IANA time zone") String zone) {
            return "noon in " + zone;
        }
    }

    @Test
    void a_parameter_without_a_name_fails_when_the_tool_is_made_naming_method_and_parameter() {
        assertThatThrownBy(() -> MethodTool.of(new Clock()::currentTime)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Clock.currentTime").hasMessageContaining("arg0")
                .hasMessageContaining("@ToolParameter(name");
    }

    @Test
    void the_long_form_of_the_annotations_names_the_tool_and_its_parameter() {
        Tool localTime = MethodTool.of(new Clock()::localTime);

        assertThat(localTime.definition().name()).isEqualTo("local_time");
        assertThat(localTime.execute(new ToolCall("c1", "local_time", Map.of("zone", "Asia/Tokyo"))))
                .isEqualTo(ToolOutput.ok("noon in Asia/Tokyo"));
    }
}
