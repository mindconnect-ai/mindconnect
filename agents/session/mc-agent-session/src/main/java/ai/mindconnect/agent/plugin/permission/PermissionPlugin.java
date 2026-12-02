package ai.mindconnect.agent.plugin.permission;

import ai.mindconnect.agent.session.port.out.SessionStore;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import ai.mindconnect.plugin.Setting;
import ai.mindconnect.agent.session.port.out.ApprovalMemory;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.tool.AliasTool;
import ai.mindconnect.agent.loop.tool.AskUserTool;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.plugin.BeforeOutcome;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Permissions: which tools a session sees and which calls wait for the user.
 * One set of rules, asked twice — when tools are offered, by name, and when
 * a tool is called. A tool being installed therefore says nothing about it
 * being usable.
 */
public final class PermissionPlugin implements Plugin {

    /**
     * What holds for a tool no rule covers. Nothing set is the safe default: a tool that says it
     * changes things ({@code Tool.needsApproval()}) asks, every other runs. {@link PermissionEffect#ALLOW}
     * is the explicit choice to let every un-ruled tool run unasked, the changing ones included;
     * {@link PermissionEffect#ASK} asks for every one, {@link PermissionEffect#ASK_EVERY_TIME} does
     * so without counting a remembered approval, {@link PermissionEffect#DENY} offers none.
     */
    public static final Setting<PermissionEffect> UNRULED = Setting.of("agent.tools.unruled",
            "what holds for a tool no permission rule covers: ALLOW, ASK, ASK_EVERY_TIME or DENY; unset, a tool that "
                    + "changes things asks and every other runs",
            text -> PermissionEffect.valueOf(text.strip().toUpperCase(Locale.ROOT)))
            .whenNeeded();

    /**
     * How long a tool approval waits for an answer before the call is rejected as by a user, with a
     * result that says nobody answered. One rule for every approval of a session tree, a sub-agent's
     * in the background included; {@link Duration#ZERO} rejects at once — how a program without a
     * user says that nobody will answer. A negative duration, such as {@link #NO_APPROVAL_TIME_LIMIT},
     * sets no limit: the approval waits until it is answered, and nothing is queued to reject it —
     * where an answer may come days later, a limit that long would keep a queued task per approval.
     */
    public static final Setting<Duration> APPROVAL_TIME_LIMIT = Setting.duration("agent.approval.time-limit",
            "how long a tool approval waits for an answer before the call is rejected, e.g. 10m; "
                    + "0s rejects at once, a negative value such as -1s sets no limit")
            .defaultsTo(Duration.ofMinutes(10));

    /** The value of {@link #APPROVAL_TIME_LIMIT} for an approval that waits until it is answered. */
    public static final Duration NO_APPROVAL_TIME_LIMIT = Duration.ofSeconds(-1);

    private ToolApproval approval;

    @Override
    public String name() {
        return "permissions";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(UNRULED, APPROVAL_TIME_LIMIT);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.contribute(PluginTool.class, PluginTool.whenBound(AskUserTool.NAME));
        // "Allow for this session" is kept with the session, wherever the sessions are kept.
        registry.provideDefault(ApprovalMemory.class, () -> new SessionApprovalMemory(registry.supplier(SessionStore.class)));
        approval = new ToolApproval(registry.supplier(ApprovalMemory.class));
        registry.contribute(SessionToolResolver.class,
                SessionToolResolver.of(ToolResolver.of(List.of(new AskUserTool()))));

        // What a tool says of itself decides between running and asking, never whether it is offered.
        // First in order, so last of the after-hooks: the final offer, with the tools plugins add and
        // the names bindings give them.
        registry.after(SessionHook.TOOL_OFFER, (context, tools) -> tools.stream()
                .filter(tool -> effect(registry, tool.name(), context, () -> false) != PermissionEffect.DENY)
                .toList(), Ordered.FIRST);

        SessionToolResolver everyTool = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class));
        registry.before(SessionHook.TOOL_CALL, invocation ->
                switch (effect(registry, invocation.call().toolName(), invocation.context(),
                        () -> everyTool.forSession(invocation.context().agent(), invocation.context().session())
                                .resolve(invocation.call().toolName()).map(Tool::needsApproval).orElse(false))) {
                    case ALLOW -> BeforeOutcome.proceed(invocation);
                    case DENY -> BeforeOutcome.stop(ToolOutput.failed(
                            "Error: " + invocation.call().toolName() + " is not permitted here"));
                    case ASK -> approval.ask(invocation, true);
                    case ASK_EVERY_TIME -> approval.ask(invocation, false);
                });
    }

    /**
     * What holds for a tool the agent calls by {@code name}, decided as a bare loop decides it
     * ({@link PermissionRule#effectOf(List, String, String, Optional, BooleanSupplier)}): the strongest of
     * the rules of every source — those naming the tool and those naming the alias it is called by — the
     * setting for un-ruled tools and what the tool says of itself. Last, an agent binding that says to ask
     * makes a tool that would run ask; it never lets a denied tool through, nor turns asking every time
     * into asking once.
     */
    private PermissionEffect effect(PluginRegistry registry, String name, AgentContext context,
                                    BooleanSupplier toolAsks) {
        boolean bindingAsks = context.agent().binding(name).map(ToolBinding::needsApproval).orElse(false);
        PermissionEffect effect = PermissionRule.effectOf(registry.all(PermissionRuleSource.class).stream()
                .flatMap(source -> source.rules(context.session()).stream())
                .toList(), name, AliasTool.registryName(context.agent(), name), registry.findSetting(UNRULED),
                toolAsks);
        return effect == PermissionEffect.ALLOW && bindingAsks ? PermissionEffect.ASK : effect;
    }
}
