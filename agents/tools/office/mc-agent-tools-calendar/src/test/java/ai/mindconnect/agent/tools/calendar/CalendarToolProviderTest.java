package ai.mindconnect.agent.tools.calendar;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ConnectionResolver;

/** One family of calendar tools for every kind of account, and every change a tool of its own. */
class CalendarToolProviderTest {

    @Test
    void the_names_are_the_same_whatever_the_account_is() {
        CalendarToolProvider provider = new CalendarToolProvider();

        assertThat(provider.group()).isEqualTo("office");
        assertThat(provider.subgroup("calendar_events")).contains("Calendar");
        assertThat(provider.toolNames()).containsExactlyInAnyOrder("calendar_calendars", "calendar_events",
                        "calendar_read", "calendar_create", "calendar_update", "calendar_delete")
                // Nothing names a provider: CalDAV, Outlook and Google are the same six tools.
                .noneMatch(n -> n.startsWith("gcalendar_") || n.startsWith("outlook_"));
        // Nothing bound: nothing offered.
        assertThat(provider.isAvailable()).isFalse();
        assertThat(provider.create(new ToolRequest(ToolBinding.of("calendar_events"), Optional.empty()))).isEmpty();
    }

    @Test
    void a_catalog_asking_for_nobody_in_particular_sees_each_tool_without_a_user_but_cannot_run_it() {
        CalendarToolProvider provider = new CalendarToolProvider()
                .bind(new CalendarAccounts(ConnectionResolver.none(), List.of()));

        for (String name : provider.toolNames()) {
            Tool tool = provider.create(new ToolRequest(ToolBinding.of(name), Optional.empty())).orElseThrow();
            assertThat(tool.definition().name()).isEqualTo(name);
            assertThat(tool.execute(ToolCall.of("c1", name, Map.of()))).isInstanceOfSatisfying(ToolOutput.Completed.class,
                    done -> assertThat(done.failed()).isTrue());
        }
        assertThat(provider.create(new ToolRequest(ToolBinding.of("calendar_delete"), Optional.empty())).orElseThrow().needsApproval()).isTrue();
        assertThat(provider.create(new ToolRequest(ToolBinding.of("calendar_events"), Optional.of(ToolCallScope.NONE)))).isEmpty();
    }
}
