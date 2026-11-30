package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.port.out.TimeZones;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;

import java.util.Optional;
import java.time.Clock;

public final class CurrentDateTimeToolFactory implements ToolFactory {

    /** Whose local time: the host's resolver, the JVM's zone without one. */
    private TimeZones zones = TimeZones.system();

    @Override public String name() { return "get_current_datetime"; }

    @Override public String group() { return "utilities"; }

    @Override public void bind(ToolEnvironment env) { this.zones = TimeZones.of(env); }

    @Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        TimeZones resolver = zones;
        return new CurrentDateTimeTool(Clock.systemUTC(),
                () -> resolver.zoneOf(caller.map(ToolCallScope::userId).orElse(null)));
    }
}
