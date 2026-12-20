package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.loop.port.out.ToolCallListener;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.in.SessionLifecycleListener;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.BackgroundWork;
import ai.mindconnect.agent.session.port.out.BackgroundWorker;
import ai.mindconnect.agent.session.port.out.ChildSessionFactory;
import ai.mindconnect.agent.session.port.out.ModelSettingsResolver;
import ai.mindconnect.agent.session.port.out.PromptVariableProvider;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.session.port.out.SessionEventPublisher;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.port.out.ToolOfferPolicy;
import ai.mindconnect.agent.session.service.DefaultSessionService;
import ai.mindconnect.agent.session.service.HookRunner;
import ai.mindconnect.agent.session.service.HookedModelGateway;
import ai.mindconnect.agent.session.service.InstructionRenderer;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.session.service.SessionFork;
import ai.mindconnect.agent.session.service.SessionUsageReader;
import ai.mindconnect.agent.session.service.SystemSessionRepository;
import ai.mindconnect.agent.session.service.TurnAcceptor;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.taskqueue.LoggingTaskListener;
import ai.mindconnect.taskqueue.SharedStateStore;
import ai.mindconnect.taskqueue.TaskListener;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskStore;
import ai.mindconnect.taskqueue.TaskWorker;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemorySharedStateStore;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The turn service on the task queue, as a plugin: provides the session and turn services and
 * background work, on the task queue the registry provides. This is the one place of the turn
 * service that looks anything up in the registry.
 */
public final class TaskQueuePlugin implements Plugin {

    /**
     * Off, this runtime puts no worker on the queue: it reads and queues, another runtime runs
     * the work. For a program that only reads, such as a command that lists sessions.
     */
    public static final Setting<Boolean> RUN_WORKERS = Setting.flag("task-queue.run-workers",
            "whether this runtime runs turns and tool calls from its queue; false only reads and queues")
            .formerly("agent.task-queue.run-workers").defaultsTo(true);

    /** How much longer than the queue's cancel grace a deletion waits for what it stopped. */
    private static final Duration STOP_MARGIN = Duration.ofSeconds(5);

    private PluginRegistry installedIn;
    /** The waits of the turn service, once it is built: closing the plugin fails those still under way. */
    private volatile StopWaiters stopWaiters;
    /** The hub, once it is built: closing the plugin lets go of the listeners that still have their place. */
    private volatile SessionEventHub sessionEventHub;

    /**
     * The queue of one process on {@code store}, as every runtime builds it: failures logged, finished
     * tasks kept and swept as the installation's settings say.
     */
    public static LocalTaskQueue localQueue(TaskStore store, PluginRegistry registry) {
        LocalTaskQueue queue = new LocalTaskQueue(store);
        queue.addListener(LoggingTaskListener.failuresOnly());
        return queue.withRetention(registry.getSetting(InstallationSetting.TASK_QUEUE_RETENTION))
                .withMaintenanceInterval(registry.getSetting(InstallationSetting.TASK_QUEUE_MAINTENANCE_INTERVAL))
                .withCancelGrace(registry.getSetting(InstallationSetting.TASK_QUEUE_CANCEL_GRACE));
    }

    @Override
    public String name() {
        return "runtime";
    }

    @Override
    public Set<Class<?>> requires() {
        return Set.of(SessionStore.class, ModelGateway.class, ScopeSupplier.class, TaskQueue.class, ObjectMapper.class);
    }

    @Override
    public List<Setting<?>> settings() {
        // The queue's own settings, read by whichever plugin makes the queue: declared here, where every runtime has them.
        return List.of(RUN_WORKERS, InstallationSetting.TASK_QUEUE_RETENTION,
                InstallationSetting.TASK_QUEUE_MAINTENANCE_INTERVAL, InstallationSetting.TASK_QUEUE_CANCEL_GRACE);
    }

    @Override
    public void install(PluginRegistry registry) {
        installedIn = registry;
        // Outermost, so the last work taken up: the turns begin once every other worker is on the queue.
        registry.after(RegistryHook.START, RegistryHook.working(this::takeUpWork), Ordered.FIRST);
        registry.after(RegistryHook.CLOSE, RegistryHook.closing(this::close));
        // The order of a session's turns has to hold for every process on the queue: in memory for one process.
        registry.provideDefault(SharedStateStore.class, InMemorySharedStateStore::new);
        // Hears every turn before the listeners plugins contributed, and the queue once its work begins; reads
        // the status unchecked, as the runtime's own work, whatever thread it is told on.
        SessionStatusPublisher statusPublisher = new SessionStatusPublisher(
                sessionId -> registry.get(TurnWork.class).turnService().getSessionStatus(sessionId),
                registry.supplier(SessionStore.class), registry.supplier(SessionEventPublisher.class),
                registry.supplier(ScopeSupplier.class));
        registry.provide(SessionEventHub.class, () -> {
            sessionEventHub = new SessionEventHub(
                    registry.get(SessionStore.class), registry.get(ScopeSupplier.class),
                    new SessionEventHub.Contributed(
                            () -> Stream.concat(Stream.of(statusPublisher), registry.all(SessionListener.class).stream()).toList(),
                            () -> registry.all(SessionLifecycleListener.class)),
                    turnId -> registry.get(TurnWork.class).turnTaskMapper().withTurnsAbove(turnId));
            return sessionEventHub;
        });
        registry.provide(SessionEventPublisher.class, () -> registry.get(SessionEventHub.class));
        registry.contribute(SessionCleanup.class, new SessionCleanup() {
            @Override
            public void onDeleting(Session session) {
                registry.get(TurnWork.class).cleanup().onDeleting(session);
            }

            @Override
            public void onDeleted(Session session) {
                registry.get(TurnWork.class).cleanup().onDeleted(session);
                registry.get(SessionEventHub.class).forget(session);
            }
        });
        // The turn service is asked at the time of a count, when it is built: it is not needed to open a session.
        registry.provide(SessionService.class, () -> new DefaultSessionService(
                registry.get(SessionStore.class), registry.get(SessionRepository.class),
                new SessionFork(registry.get(SessionStore.class)),
                // A session's usage counts every session under it, whoever asks.
                new SessionUsageReader(registry.get(SessionStore.class), SystemSessionRepository.of(
                        registry.get(SessionRepository.class), registry.get(ScopeSupplier.class)),
                        turnId -> registry.get(TurnWork.class).turnService().findTurn(turnId)),
                registry.get(SessionEventHub.class)));
        registry.provide(QueuedBackgroundWork.class,
                () -> new QueuedBackgroundWork(registry.get(TaskQueue.class),
                        () -> registry.all(BackgroundWorker.class), registry.get(ScopeSupplier.class)));
        registry.provide(BackgroundWork.class, () -> registry.get(QueuedBackgroundWork.class));
        registry.provide(TurnWork.class, () -> turnWork(registry, statusPublisher));
        registry.provide(TurnService.class, () -> registry.get(TurnWork.class).turnService());
    }

    /** Builds the turn service with its workers and listeners, and puts none of them on the queue. */
    private TurnWork turnWork(PluginRegistry registry, SessionStatusPublisher statusPublisher) {
        TaskQueue queue = registry.get(TaskQueue.class);
        SessionStore sessionStore = registry.get(SessionStore.class);
        ScopeSupplier scope = registry.get(ScopeSupplier.class);
        HookRunner hookRunner = registry::run;
        SessionToolResolver sessionToolResolver = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class));
        SessionEventHub hub = registry.get(SessionEventHub.class);
        TurnAcceptor acceptor = new TurnAcceptor(sessionStore, () -> registry.all(ModelSettingsResolver.class), hookRunner);
        // One line of turns for the turn service, its workers and the cleanup.
        SessionTurnOrder order = new SessionTurnOrder(registry.get(SharedStateStore.class), scope);
        TurnTaskMapper turnTaskMapper = new TurnTaskMapper(queue, scope, order, registry.get(ObjectMapper.class), sessionStore);
        TurnStream turnStream = new TurnStream(hub, turnTaskMapper, queue);
        ToolCallListener toolCallListener = new StoredToolCallListener(sessionStore, turnStream);
        InterruptionAnswerDispatcher answerDispatcher =
                new InterruptionAnswerDispatcher(sessionStore, queue, turnTaskMapper, turnStream,
                        new InterruptionAnswerHook(hookRunner, scope), scope);
        ApprovalTimeLimit approvalTimeLimit = new ApprovalTimeLimit(queue,
                registry.getSetting(PermissionPlugin.APPROVAL_TIME_LIMIT), turnTaskMapper, answerDispatcher);
        TurnQueueing queueing = new TurnQueueing(turnTaskMapper, order, answerDispatcher, scope);
        // The turns under a session are stopped and cleaned up whoever the call runs for.
        Function<SessionId, List<SessionId>> childSessions = sessionId -> SystemSessionRepository.of(
                registry.get(SessionRepository.class), scope).findByParent(sessionId).stream().map(Session::id).toList();
        DefaultTurnService turnService = new DefaultTurnService(acceptor, sessionStore, queue, queueing, hub, childSessions);
        stopWaiters = turnService.stopWaiters();
        SessionTurnCleanup cleanup = new SessionTurnCleanup(queue, queueing, sessionStore, childSessions,
                registry.getSetting(InstallationSetting.TASK_QUEUE_CANCEL_GRACE).plus(STOP_MARGIN));
        BackgroundTurnReporter backgroundTurnReporter = new BackgroundTurnReporter(queue, turnService);
        Map<String, TaskWorker> workers = Map.of(
                ApprovalTimeLimit.TYPE, approvalTimeLimit,
                TurnTaskMapper.TYPE, new TurnWorker(sessionStore, sessionToolResolver, turnModel(registry, hookRunner),
                        hookRunner, turnStream, turnTaskMapper, new InstructionRenderer(registry.get(PromptRenderer.class),
                                () -> registry.all(PromptVariableProvider.class))),
                TurnCloseWorker.TYPE, new TurnCloseWorker(sessionStore, queue, turnTaskMapper, toolCallListener),
                BackgroundTurnReporter.TYPE, backgroundTurnReporter,
                ToolCallWorker.TYPE, new ToolCallWorker(sessionStore, sessionToolResolver, hookRunner, turnTaskMapper,
                        new DelegatedCallDispatcher(() -> registry.find(ChildSessionFactory.class), acceptor, turnService,
                                turnTaskMapper, backgroundTurnReporter), toolCallListener, approvalTimeLimit),
                QueuedBackgroundWork.TYPE, registry.get(QueuedBackgroundWork.class));
        List<TaskListener> listeners = List.of(
                // A turn's stops are told once the queue has recorded them; at its end, what it accepted
                // and never read becomes a new turn, which the turn service submits.
                new TurnStopReporter(sessionStore, hub, turnTaskMapper, scope, queue,
                        new SteeringHandOver(sessionStore, turnService)),
                // After the stop reporter: a tree's status is read once a turn's end is told and handed on.
                statusPublisher,
                // After the stop reporter: whoever waited for a stop finds it told.
                stopWaiters);
        return new TurnWork(queue, turnService, queueing, cleanup, listeners, workers.entrySet().stream().collect(
                Collectors.toMap(Map.Entry::getKey, worker -> new CallerBoundWorker(worker.getValue(), scope))));
    }

    /** Lets the turns run: those an earlier process left go on, and submitted ones begin. */
    private void takeUpWork() {
        installedIn.get(TurnWork.class).begin(installedIn.getSetting(RUN_WORKERS));
    }

    private void close() {
        SessionEventHub hub = sessionEventHub;
        if (hub != null) {
            hub.close();
        }
        StopWaiters built = stopWaiters;
        if (built != null) {
            built.close();
        }
    }

    /** The model a turn asks: the runtime's, with the hooks around it and the offer finished by the policy, if any. */
    private static Function<AgentContext, ModelGateway> turnModel(PluginRegistry registry, HookRunner hookRunner) {
        ModelGateway gateway = registry.get(ModelGateway.class);
        ToolOfferPolicy policy = registry.find(ToolOfferPolicy.class).orElse((context, offered) -> offered);
        return context -> new HookedModelGateway(gateway, hookRunner, context, policy);
    }
}
