package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.branding.BrandedDocuments;
import ai.mindconnect.agent.admin.task.TaskMonitor;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOffer;
import ai.mindconnect.agent.admin.ui.shell.AboutUiService;
import ai.mindconnect.agent.admin.ui.shell.ApiExplorerUiService;
import ai.mindconnect.agent.admin.ui.shell.EntryUiService;
import ai.mindconnect.agent.admin.ui.shell.IconCatalogUiService;
import ai.mindconnect.agent.admin.ui.shell.NotificationUiService;
import ai.mindconnect.agent.admin.ui.shell.TaskMonitorUiService;
import ai.mindconnect.agent.admin.ui.shell.MenuLiveParticipant;
import ai.mindconnect.agent.admin.ui.shell.TaskBoardLiveParticipant;
import ai.mindconnect.agent.admin.ui.shell.UserStream;
import ai.mindconnect.agent.admin.ui.shell.UserStreamUiService;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.ui.shared.LiveParticipant;
import ai.mindconnect.agent.ui.shared.MenuRequest;
import ai.mindconnect.common.Facade;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.user.port.in.UserService;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Admin UI, shell part: the layout around every screen, the entry page, the About and API dialogs, the icons,
 * the notification bell, the task board and the live stream every page attaches to; closing stops the board and
 * the stream.
 */
@Facade
public final class ShellAdminUi implements AutoCloseable {

    static final List<Class<?>> REQUIRED_SERVICES = List.of(TaskQueue.class, ObjectMapper.class);

    private final TaskMonitor taskMonitor;
    private final UserStream userStream;
    private final MenuLiveParticipant menuLiveParticipant;
    private final AdminLayoutFactory adminLayoutFactory;
    private final AboutUiService aboutUiService;
    private final ApiExplorerUiService apiExplorerUiService;
    private final EntryUiService entryUiService;
    private final IconCatalogUiService iconCatalogUiService;
    private final NotificationUiService notificationUiService;
    private final TaskMonitorUiService taskMonitorUiService;
    private final UserStreamUiService userStreamUiService;

    public ShellAdminUi(AdminUiInput input, NamespaceOffer namespaceOffer,
                        BrandedDocuments brandedDocuments) {
        LocalManagementRuntime runtime = input.runtime();
        UserService userService = runtime.userService();
        NamespaceService namespaceService = runtime.namespaceService();

        this.taskMonitor = new TaskMonitor((LocalTaskQueue) runtime.get(TaskQueue.class), runtime);
        this.adminLayoutFactory = new AdminLayoutFactory(input, taskMonitor, namespaceOffer);
        this.menuLiveParticipant = new MenuLiveParticipant(adminLayoutFactory::menu,
                request -> new MenuRequest(Optional.of(request.user()),
                        adminLayoutFactory.shapesCurrentNamespace(Optional.of(request.user()))),
                input.extensionInput().menuContributions(), runtime.scopeSupplier(),
                MenuLiveParticipant.BUNDLED_WITHIN);
        LiveParticipant taskBoard = new TaskBoardLiveParticipant(taskMonitor,
                user -> lastChosenNamespace(userService, namespaceService, user));
        this.userStream = new UserStream(() -> Stream.concat(Stream.of(taskBoard, menuLiveParticipant),
                input.extensionInput().liveParticipants().get().stream()).toList(), runtime.get(ObjectMapper.class));

        this.aboutUiService = new AboutUiService(input.host().buildInfo());
        this.apiExplorerUiService = new ApiExplorerUiService();
        this.entryUiService = new EntryUiService(brandedDocuments);
        this.iconCatalogUiService = new IconCatalogUiService();
        this.notificationUiService = new NotificationUiService(runtime);
        this.taskMonitorUiService = new TaskMonitorUiService(taskMonitor, runtime);
        this.userStreamUiService = new UserStreamUiService(userStream, runtime);
    }

    private static Optional<Namespace> lastChosenNamespace(UserService userService, NamespaceService namespaceService,
                                                           UserId user) {
        return userService.activeNamespace(user).filter(namespace -> namespaceService.canAccess(user, namespace));
    }

    public List<Object> endpoints() {
        return List.of(aboutUiService, apiExplorerUiService, entryUiService, iconCatalogUiService,
                notificationUiService, taskMonitorUiService, userStreamUiService);
    }

    public AdminLayoutFactory adminLayoutFactory() {
        return adminLayoutFactory;
    }

    public AboutUiService aboutUiService() {
        return aboutUiService;
    }

    public ApiExplorerUiService apiExplorerUiService() {
        return apiExplorerUiService;
    }

    public EntryUiService entryUiService() {
        return entryUiService;
    }

    public IconCatalogUiService iconCatalogUiService() {
        return iconCatalogUiService;
    }

    public NotificationUiService notificationUiService() {
        return notificationUiService;
    }

    public TaskMonitorUiService taskMonitorUiService() {
        return taskMonitorUiService;
    }

    public UserStreamUiService userStreamUiService() {
        return userStreamUiService;
    }

    @Override
    public void close() {
        userStream.close();
        menuLiveParticipant.close();
        taskMonitor.shutdown();
    }
}
