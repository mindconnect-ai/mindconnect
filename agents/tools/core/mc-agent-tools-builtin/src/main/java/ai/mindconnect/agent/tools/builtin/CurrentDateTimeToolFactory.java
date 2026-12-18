package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolProvider;

import java.util.Optional;
import java.util.Set;
import java.time.Clock;

public final class CurrentDateTimeToolFactory implements ToolProvider {

    /** Whose local time: the host's resolver, the JVM's zone without one. */
    private UserTimeZone userTimeZone = UserTimeZone.system();

    @Override public Set<String> toolNames() { return Set.of(CurrentDateTimeTool.NAME); }

    @Override public String group() { return "utilities"; }

    @Override public void bind(ToolEnvironment env) { this.userTimeZone = UserTimeZone.of(env); }

    @Override public Optional<Tool> create(ToolRequest request) {
        UserTimeZone resolver = userTimeZone;
        return Optional.of(new CurrentDateTimeTool(Clock.systemUTC(),
                () -> resolver.zoneOf(request.caller().flatMap(ToolCallScope::userId).orElse(null))));
    }
}
