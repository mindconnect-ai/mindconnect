package ai.mindconnect.agent.plugin.permission;

import java.util.Optional;
import ai.mindconnect.agent.session.port.out.SessionStore;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import ai.mindconnect.agent.session.port.out.ApprovalMemory;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.plugin.setting.Setting;
import java.util.function.BooleanSupplier;

import ai.mindconnect.agent.loop.domain.PermissionMode;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.service.ToolPermission;
import ai.mindconnect.agent.loop.tool.AskUserTool;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.hook.BeforeOutcome;

/**
 * Permissions: the rules of every source, the permission mode, the
 * question a call that has to ask puts to the user and the approvals remembered
 * for a session. The decision is asked twice — when the runtime finishes the
 * offer ({@code ToolOfferPolicy}) and when a tool is called. A tool being
 * installed therefore says nothing about it being usable.
 */
public final class PermissionPlugin implements Plugin {

    /**
     * What holds for a tool where no rule decides ({@link PermissionMode}); {@link PermissionMode#DEFAULT}
     * is the safe default: a tool that changes things ({@code Tool.needsApproval()}) asks, every other runs.
     * Formerly {@code agent.tools.unruled}, whose {@code ASK_EVERY_TIME} reads as {@code ASK}.
     */
    public static final Setting<PermissionMode> PERMISSION_MODE = Setting.of("agent.tools.permission-mode",
            "what holds for a tool no permission rule decides: DEFAULT, ALLOW, ASK or DENY; DEFAULT asks for a tool "
                    + "that changes things and runs every other",
            text -> PermissionMode.valueOf(text.strip().toUpperCase(Locale.ROOT)))
            .formerly("agent.tools.unruled").formerValue("ask_every_time", "ASK")
            .defaultsTo(PermissionMode.DEFAULT);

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
        return List.of(PERMISSION_MODE, APPROVAL_TIME_LIMIT);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.contribute(PluginTool.class, PluginTool.whenBound(AskUserTool.NAME));
        // "Allow for this session" is kept with the session, wherever the sessions are kept.
        registry.provideDefault(ApprovalMemory.class, () -> new SessionApprovalMemory(registry.supplier(SessionStore.class)));
        approval = new ToolApproval(registry.supplier(ApprovalMemory.class));
        registry.contribute(SessionToolResolver.class,
                SessionToolResolver.of(ToolResolver.of(List.of(new AskUserTool()))));

        SessionToolResolver everyTool = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class));
        registry.before(SessionHook.TOOL_CALL, invocation ->
                switch (decision(registry, invocation.call().toolName(), invocation.context(),
                        () -> everyTool.forSession(invocation.context().agent(), invocation.context().session())
                                .resolve(invocation.call().toolName()).map(Tool::needsApproval).orElse(false))) {
                    case RUN -> BeforeOutcome.proceed(invocation);
                    case DENY -> BeforeOutcome.stop(ToolOutput.failed(
                            "Error: " + invocation.call().toolName() + " is not permitted here"));
                    case CONFIRM -> approval.ask(invocation, true);
                    case ASK -> approval.ask(invocation, false);
                });
    }

    /** {@code offered} without the tools the decision denies: the last step of the offer, which the runtime takes. */
    public static List<ToolDefinition> withoutDenied(PluginRegistry registry, AgentContext context,
                                                     List<ToolDefinition> offered) {
        return offered.stream()
                .filter(tool -> decision(registry, tool.name(), context, () -> false) != ToolPermission.Decision.DENY)
                .toList();
    }

    /** What a call of the agent under {@code name} does, ruled on with the rules of every source. */
    private static ToolPermission.Decision decision(PluginRegistry registry, String name, AgentContext context,
                                                    BooleanSupplier toolChangesThings) {
        return ToolPermission.decide(registry.all(PermissionRuleSource.class).stream()
                        .flatMap(source -> source.rules(Optional.ofNullable(context.session().userId()),
                                context.session().directories()).stream()).toList(),
                registry.getSetting(PERMISSION_MODE), context.agent().binding(name).orElse(ToolBinding.of(name)),
                toolChangesThings);
    }
}
