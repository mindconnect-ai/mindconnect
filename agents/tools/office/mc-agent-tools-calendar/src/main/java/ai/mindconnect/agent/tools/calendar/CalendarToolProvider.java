package ai.mindconnect.agent.tools.calendar;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tools.mail.OfficeTool;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.port.out.ConnectionResolver;
import ai.mindconnect.agent.tool.port.out.MultiToolProvider;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;

import java.util.Optional;
import java.util.Set;

/**
 * The calendar tools: one set for every calendar account a user connected,
 * whatever kind it is — {@code calendar_calendars}, {@code calendar_events},
 * {@code calendar_read}, {@code calendar_create}, {@code calendar_update},
 * {@code calendar_delete}.
 *
 * <p>A call names its account as {@code provider.key} ({@code caldav.web}),
 * or asks {@code all} where a listing can span them. Which kinds exist is
 * {@link CalendarAccounts}' business: CalDAV with that module on the
 * classpath, and whatever else a distribution plugs in.
 *
 * <p>The three that change something are tools of their own, so an agent's
 * binding can make them ask the user first while reading runs freely.
 */
public class CalendarToolProvider implements MultiToolProvider {

    private CalendarTools calendar;
    /** Where the host shows one appointment; null when it has no screen for it, and the tools list no links. */
    private EventLink link;
    /** The kinds of account the tools reach; empty until bound. */
    private Set<String> providers = Set.of();

    @Override
    public Set<String> toolNames() {
        return CalendarTools.NAMES;
    }

    @Override
    public String group() {
        return "office";
    }

    @Override
    public String subgroup(String toolName) {
        return "Calendar";
    }

    /** The host's own {@link CalendarAccounts} when it has one, else one on the runtime's connections. */
    @Override
    public void bind(ToolEnvironment env) {
        link = env.find(EventLink.class).orElse(null);
        bind(env.find(CalendarAccounts.class)
                .orElseGet(() -> env.find(ConnectionResolver.class).map(CalendarAccounts::new).orElse(null)),
                UserTimeZone.of(env));
    }

    /** The registry directly, in the JVM's zone — for a host without an environment, and for tests. */
    public CalendarToolProvider bind(CalendarAccounts accounts) {
        return bind(accounts, UserTimeZone.system());
    }

    /**
     * With the zone each user lives in: a time the model writes without an
     * offset is read in the calling user's zone, asked on every call, and the
     * times the tools show are in it too.
     */
    public CalendarToolProvider bind(CalendarAccounts accounts, UserTimeZone userTimeZone) {
        this.calendar = accounts == null ? null
                : new CalendarTools(accounts, userTimeZone == null ? UserTimeZone.system() : userTimeZone, link);
        this.providers = accounts == null ? Set.of() : Set.copyOf(accounts.providers());
        return this;
    }

    /** Every tool runs on any calendar account the user connected. */
    @Override
    public Set<String> connectionProviders(String toolName) {
        return providers;
    }

    @Override
    public boolean isAvailable() {
        return calendar != null;
    }

    @Override
    public Optional<Tool> create(String toolName, ToolBinding binding, Optional<ToolCallScope> caller) {
        UserId user = caller.flatMap(ToolCallScope::userId).orElse(null);
        if (calendar == null || (user == null && caller.isPresent())) return Optional.empty();
        // Asked by nobody in particular, a catalog wants to look at the tool: it runs for a user only.
        return user == null ? calendar.create(toolName, null).map(OfficeTool::toLookAt) : calendar.create(toolName, user);
    }
}
