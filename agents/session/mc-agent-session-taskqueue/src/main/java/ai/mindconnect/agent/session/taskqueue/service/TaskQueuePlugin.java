package ai.mindconnect.agent.session.taskqueue.service;

import java.util.stream.Stream;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import ai.mindconnect.taskqueue.memory.InMemorySharedStateStore;
import java.util.function.Supplier;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.loop.port.out.ToolCallListener;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.in.SessionLifecycleListener;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.BackgroundWork;
import ai.mindconnect.agent.session.port.out.BackgroundWorker;
import ai.mindconnect.agent.session.port.out.ChildSessionFactory;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.session.port.out.ModelSettingsResolver;
import ai.mindconnect.agent.session.port.out.PromptVariableProvider;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.session.port.out.SessionEventPublisher;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.service.DefaultSessionService;
import ai.mindconnect.agent.session.service.HookRunner;
import ai.mindconnect.agent.session.service.HookedModelGateway;
import ai.mindconnect.agent.session.port.out.ToolOfferPolicy;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.service.InstructionRenderer;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.session.service.SessionFork;
import ai.mindconnect.agent.session.service.SessionUsageReader;
import ai.mindconnect.agent.session.service.TurnAcceptor;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;
import ai.mindconnect.taskqueue.LoggingTaskListener;
import ai.mindconnect.taskqueue.SharedStateStore;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskStore;
import ai.mindconnect.taskqueue.TaskWorker;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;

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

    /**
     * Where turns and tool calls run, asked for when the first service needs it — a queue whose
     * store is built from the runtime's own services exists only then; the plugin registers its
     * workers on it and does not close it.
     */
    private Supplier<TaskQueue> queue;

    /** One line of turns for the turn service, its workers and the cleanup; made on first use. */
    private SessionTurnOrder order;
    private TurnTaskMapper turnTaskMapper;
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
        return queue.withRetention(registry.setting(InstallationSetting.TASK_QUEUE_RETENTION))
                .withMaintenanceInterval(registry.setting(InstallationSetting.TASK_QUEUE_MAINTENANCE_INTERVAL))
                .withCancelGrace(registry.setting(InstallationSetting.TASK_QUEUE_CANCEL_GRACE));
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
        queue = registry.supplier(TaskQueue.class);
        // The order of a session's turns has to hold for every process on the queue: in memory for one process.
        registry.provideDefault(SharedStateStore.class, InMemorySharedStateStore::new);
        // Hears every turn before the listeners plugins contributed, and the queue once the turn service is built.
        SessionStatusPublisher statusPublisher = new SessionStatusPublisher(
                sessionId -> registry.get(TurnService.class).sessionStatus(sessionId),
                registry.supplier(SessionStore.class), registry.supplier(SessionEventPublisher.class),
                registry.supplier(ScopeSupplier.class));
        registry.provide(SessionEventHub.class, () -> {
            sessionEventHub = new SessionEventHub(
                    registry.get(SessionStore.class), registry.get(ScopeSupplier.class),
                    new SessionEventHub.Contributed(
                            () -> Stream.concat(Stream.of(statusPublisher), registry.all(SessionListener.class).stream()).toList(),
                            () -> registry.all(SessionLifecycleListener.class)),
                    turnId -> turnsAbove(registry, turnId));
            return sessionEventHub;
        });
        registry.provide(SessionEventPublisher.class, () -> registry.get(SessionEventHub.class));
        // A session that is deleted takes its unfinished turns, its line of turns and what the hub kept for it along.
        registry.contribute(SessionCleanup.class, session -> {
            TurnTaskMapper mapper = turnTaskMapper(registry);
            new SessionTurnCleanup(queue.get(), mapper, order).deleted(session);
        });
        registry.contribute(SessionCleanup.class, session -> registry.get(SessionEventHub.class).forget(session));
        // The turn service is asked at the time of a fork or a count, when it is built: it is not needed to open a session.
        registry.provide(SessionService.class, () -> new DefaultSessionService(
                registry.get(SessionStore.class), registry.get(SessionRepository.class),
                new SessionFork(registry.get(SessionStore.class),
                        sessionId -> registry.get(TurnService.class).findUnfinishedTurn(sessionId)),
                new SessionUsageReader(registry.get(SessionStore.class), registry.get(SessionRepository.class),
                        turnId -> registry.get(TurnService.class).findTurn(turnId)),
                registry.get(SessionEventHub.class)));
        registry.provide(QueuedBackgroundWork.class,
                () -> new QueuedBackgroundWork(queue.get(),
                        () -> registry.all(BackgroundWorker.class), registry.get(ScopeSupplier.class)));
        registry.provide(BackgroundWork.class, () -> registry.get(QueuedBackgroundWork.class));
        // Built once and on first use: by then every plugin is installed, and
        // building it is what puts the workers on the queue.
        registry.provide(TurnService.class, () -> {
            TaskQueue queue = this.queue.get();
            // Without workers the queue claims nothing: it only keeps what is submitted.
            BiConsumer<String, TaskWorker> work = registry.setting(RUN_WORKERS)
                    ? queue::register : (type, worker) -> { };
            SessionStore sessionStore = registry.get(SessionStore.class);
            HookRunner hookRunner = registry::run;
            SessionToolResolver sessionToolResolver = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class));
            SessionEventHub sessionEventHub = registry.get(SessionEventHub.class);
            TurnAcceptor acceptor = new TurnAcceptor(sessionStore,
                    () -> registry.all(ModelSettingsResolver.class), hookRunner);
            ScopeSupplier scope = registry.get(ScopeSupplier.class);
            TurnTaskMapper turnTaskMapper = turnTaskMapper(registry);
            TurnStream turnStream = new TurnStream(sessionEventHub, turnTaskMapper, queue);
            ToolCallListener toolCallListener = new StoredToolCallListener(sessionStore, turnStream, turnTaskMapper);
            InterruptionAnswerDispatcher answerDispatcher =
                    new InterruptionAnswerDispatcher(sessionStore, queue, turnTaskMapper, turnStream, scope);
            ApprovalTimeLimit approvalTimeLimit = new ApprovalTimeLimit(queue,
                    registry.setting(PermissionPlugin.APPROVAL_TIME_LIMIT), turnTaskMapper, answerDispatcher);
            work.accept(ApprovalTimeLimit.TYPE, new CallerBoundWorker(approvalTimeLimit, scope));
            DefaultTurnService turnService = new DefaultTurnService(acceptor, sessionStore, queue,
                    new TurnQueueing(turnTaskMapper, order, answerDispatcher, scope), sessionEventHub,
                    sessionId -> registry.get(SessionRepository.class).findByParent(sessionId).stream()
                            .map(Session::id).toList());
            // A turn's stops are told once the queue has recorded them; at its end, what it accepted
            // and never read becomes a new turn, which the turn service submits.
            queue.addListener(new TurnStopReporter(sessionStore, sessionEventHub, turnTaskMapper, scope, queue,
                    new SteeringHandOver(sessionStore, turnService)));
            // After the stop reporter: a tree's status is read once a turn's end is told and handed on.
            queue.addListener(statusPublisher);
            // After the stop reporter: whoever waited for a stop finds it told.
            stopWaiters = turnService.stopWaiters();
            queue.addListener(stopWaiters);
            work.accept(TurnTaskMapper.TYPE, new CallerBoundWorker(
                    new TurnWorker(sessionStore, sessionToolResolver, turnModel(registry, hookRunner), hookRunner, turnStream, turnTaskMapper,
                            new InstructionRenderer(registry.get(PromptRenderer.class),
                                    () -> registry.all(PromptVariableProvider.class))),
                    scope));
            work.accept(TurnCloseWorker.TYPE, new CallerBoundWorker(
                    new TurnCloseWorker(sessionStore, queue, turnTaskMapper, toolCallListener), scope));
            BackgroundTurnReporter backgroundTurnReporter = new BackgroundTurnReporter(queue, turnService);
            work.accept(BackgroundTurnReporter.TYPE, new CallerBoundWorker(backgroundTurnReporter, scope));
            work.accept(ToolCallWorker.TYPE, new CallerBoundWorker(
                    new ToolCallWorker(sessionStore, sessionToolResolver, hookRunner, turnTaskMapper, new DelegatedCallDispatcher(
                            () -> registry.find(ChildSessionFactory.class), acceptor, turnService, turnTaskMapper,
                            backgroundTurnReporter), toolCallListener, approvalTimeLimit), scope));
            work.accept(QueuedBackgroundWork.TYPE, new CallerBoundWorker(
                    registry.get(QueuedBackgroundWork.class), scope));
            if (registry.setting(RUN_WORKERS)) {
                // What a process that died while it answered left parked goes on with the answer it kept.
                answerDispatcher.wakeAnswered();
            }
            return turnService;
        });
    }

    @Override
    public void close() {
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

    /** The turn and the turns it runs under, nearest first; the turn alone where no task of it is left. */
    private List<TurnId> turnsAbove(PluginRegistry registry, TurnId turnId) {
        return turnTaskMapper(registry).withTurnsAbove(turnId);
    }

    private synchronized TurnTaskMapper turnTaskMapper(PluginRegistry registry) {
        if (turnTaskMapper == null) {
            ScopeSupplier scope = registry.get(ScopeSupplier.class);
            order = new SessionTurnOrder(registry.get(SharedStateStore.class), scope);
            turnTaskMapper = new TurnTaskMapper(queue.get(), scope, order, registry.get(ObjectMapper.class),
                    registry.get(SessionStore.class));
        }
        return turnTaskMapper;
    }
}
