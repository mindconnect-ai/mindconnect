package ai.mindconnect.agent.session.taskqueue.service;

import java.util.Set;
import ai.mindconnect.taskqueue.memory.InMemorySharedStateStore;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.port.in.SessionEventListener;
import ai.mindconnect.agent.session.api.port.in.SessionService;
import ai.mindconnect.agent.session.api.port.in.TurnService;
import ai.mindconnect.agent.session.api.port.out.BackgroundWork;
import ai.mindconnect.agent.session.api.port.out.BackgroundWorker;
import ai.mindconnect.agent.session.api.port.out.ChildSessionFactory;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.session.api.port.out.ModelSettingsResolver;
import ai.mindconnect.agent.session.api.port.out.PromptVariableProvider;
import ai.mindconnect.agent.session.api.port.out.SessionEventPublisher;
import ai.mindconnect.agent.session.api.port.out.SessionRepository;
import ai.mindconnect.agent.session.api.port.out.SessionStore;
import ai.mindconnect.agent.session.api.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.service.DefaultSessionService;
import ai.mindconnect.agent.session.service.HookRunner;
import ai.mindconnect.agent.session.service.InstructionRenderer;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.session.service.SessionFork;
import ai.mindconnect.agent.session.service.TurnAcceptor;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.SharedStateStore;
import ai.mindconnect.taskqueue.TaskQueue;

/**
 * The turn service on the task queue, as a plugin: provides the session and turn services and
 * background work, on the task queue the registry provides. Everything it needs beyond
 * the queue it takes from the registry — the session store and the model as
 * services, agents, tools and model settings as contributions — and this is
 * the one place of the turn service that looks anything up there.
 */
public final class TaskQueuePlugin implements Plugin {

    /**
     * Where turns and tool calls run, asked for when the first service needs it — a queue whose
     * store is built from the runtime's own services exists only then; the plugin registers its
     * workers on it and does not close it.
     */
    private Supplier<TaskQueue> queue;


    @Override
    public String name() {
        return "runtime";
    }

    @Override
    public Set<Class<?>> requires() {
        return Set.of(SessionStore.class, ModelGateway.class, ScopeSupplier.class, TaskQueue.class);
    }

    @Override
    public void install(PluginRegistry registry) {
        queue = registry.supplier(TaskQueue.class);
        // The order of a session's turns has to hold for every process on the queue: in memory for one process.
        registry.provideDefault(SharedStateStore.class, InMemorySharedStateStore::new);
        registry.provide(SessionEventHub.class, () -> new SessionEventHub(
                registry.get(SessionStore.class), registry.get(ScopeSupplier.class),
                () -> registry.all(SessionEventListener.class)));
        registry.provide(SessionEventPublisher.class, () -> registry.get(SessionEventHub.class));
        // The turn service is asked at the time of a fork, when it is built: it is not needed to open one.
        registry.provide(SessionService.class, () -> new DefaultSessionService(
                registry.get(SessionStore.class), registry.get(SessionRepository.class),
                new SessionFork(registry.get(SessionStore.class),
                        sessionId -> registry.get(TurnService.class).runningTurn(sessionId)),
                registry.get(SessionEventHub.class)));
        registry.provide(QueuedBackgroundWork.class,
                () -> new QueuedBackgroundWork(queue.get(),
                        () -> registry.all(BackgroundWorker.class), registry.get(ScopeSupplier.class)));
        registry.provide(BackgroundWork.class, () -> registry.get(QueuedBackgroundWork.class));
        // Built once and on first use: by then every plugin is installed, and
        // building it is what puts the workers on the queue.
        registry.provide(TurnService.class, () -> {
            TaskQueue queue = this.queue.get();
            SessionStore sessions = registry.get(SessionStore.class);
            HookRunner hooks = registry::run;
            SessionToolResolver tools = SessionToolResolver.firstOf(() -> registry.all(SessionToolResolver.class));
            SessionEventHub events = registry.get(SessionEventHub.class);
            TurnAcceptor acceptor = new TurnAcceptor(sessions,
                    () -> registry.all(ModelSettingsResolver.class), hooks);
            ScopeSupplier scope = registry.get(ScopeSupplier.class);
            TurnTaskMapper turns = new TurnTaskMapper(queue, scope);
            ApprovalTimeLimit approvalTimeLimit = new ApprovalTimeLimit(queue,
                    registry.setting(PermissionPlugin.APPROVAL_TIME_LIMIT), turns,
                    new InterruptionAnswerDispatcher(sessions, queue, turns, events));
            queue.register(ApprovalTimeLimit.TYPE, new CallerBoundWorker(approvalTimeLimit, scope));
            // A turn's stops are told once the queue has recorded them.
            queue.addListener(new TurnStopReporter(sessions, events, turns, scope, approvalTimeLimit));
            queue.register(TurnTaskMapper.TYPE, new CallerBoundWorker(
                    new TurnWorker(sessions, tools, registry.get(ModelGateway.class), hooks, events, turns,
                            new InstructionRenderer(registry.get(PromptRenderer.class),
                                    () -> registry.all(PromptVariableProvider.class))),
                    scope));
            DefaultTurnService turnService = new DefaultTurnService(acceptor, sessions, queue,
                    registry.get(SharedStateStore.class), events, scope,
                    sessionId -> registry.get(SessionRepository.class).findByParent(sessionId).stream()
                            .map(Session::id).toList());
            BackgroundTurnReporter backgroundTurnReporter = new BackgroundTurnReporter(queue, turnService);
            queue.register(BackgroundTurnReporter.TYPE, new CallerBoundWorker(backgroundTurnReporter, scope));
            queue.register(ToolCallWorker.TYPE, new CallerBoundWorker(
                    new ToolCallWorker(sessions, tools, hooks, turns, new DelegatedCallDispatcher(
                            () -> registry.find(ChildSessionFactory.class), acceptor, turnService,
                            backgroundTurnReporter)), scope));
            queue.register(QueuedBackgroundWork.TYPE, new CallerBoundWorker(
                    registry.get(QueuedBackgroundWork.class), scope));
            return turnService;
        });
    }
}
