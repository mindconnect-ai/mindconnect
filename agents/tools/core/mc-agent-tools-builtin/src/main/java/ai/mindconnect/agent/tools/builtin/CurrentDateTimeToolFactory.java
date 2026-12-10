package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;

import java.util.Optional;
import java.time.Clock;

public final class CurrentDateTimeToolFactory implements ToolFactory {

    /** Whose local time: the host's resolver, the JVM's zone without one. */
    private UserTimeZone userTimeZone = UserTimeZone.system();

    @Override public String name() { return CurrentDateTimeTool.NAME; }

    @Override public String group() { return "utilities"; }

    @Override public void bind(ToolEnvironment env) { this.userTimeZone = UserTimeZone.of(env); }

    @Override public Tool create(ToolBinding binding, Optional<ToolCallScope> caller) {
        UserTimeZone resolver = userTimeZone;
        return new CurrentDateTimeTool(Clock.systemUTC(),
                () -> resolver.zoneOf(caller.flatMap(ToolCallScope::userId).orElse(null)));
    }
}
