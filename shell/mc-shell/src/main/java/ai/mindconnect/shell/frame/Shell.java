package ai.mindconnect.shell.frame;

import ai.mindconnect.initialdata.InitialData;
import ai.mindconnect.shell.contribution.InitialDataSet;
import ai.mindconnect.shell.contribution.ShellModule;
import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.shell.contribution.StreamSource;
import ai.mindconnect.shell.identity.AccountShellModule;
import ai.mindconnect.shell.identity.ShellApiTokenService;
import ai.mindconnect.shell.identity.ShellUserService;
import ai.mindconnect.shell.stream.ShellStream;
import ai.mindconnect.shell.stream.ShellStreamBinding;
import ai.mindconnect.shell.stream.ShellStreamUiService;
import ai.mindconnect.ui.endpoint.UiAppShell;
import ai.mindconnect.ui.endpoint.UiEndpoints;
import ai.mindconnect.ui.endpoint.UiFilter;
import ai.mindconnect.ui.endpoint.UiHandler;
import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiRoute;
import ai.mindconnect.ui.endpoint.UiRouter;

import java.util.List;
import java.util.ServiceLoader;
import java.util.stream.Stream;

/**
 * The app shell of one host, made of the modules it is handed and its own account screens: mounts their screens on the host's router inside
 * the frame, answers a browser with the document, attaches their stream sources to the one live stream and
 * installs the data they bundle. The host signs people in and puts the {@link ShellViewer} on every request.
 */
public final class Shell implements AutoCloseable {

    public static final String HOME = "/";

    /** Where a signed-in viewer signs out; the host ends the session there. */
    public static final String SIGN_OUT = "/shell/sign-out";

    private final List<ShellModule> modules;
    private final ShellLayout layout;
    private final UiFilter frame;
    private final ShellDocument document;
    private final ShellStream stream;

    public Shell(ShellHost host, ShellUserService users, ShellApiTokenService tokens, List<ShellModule> applications) {
        this.modules = Stream.concat(applications.stream(), Stream.of(new AccountShellModule(users, tokens))).toList();
        this.layout = new ShellLayout(host, modules);
        this.frame = this::framed;
        this.document = new ShellDocument(host, modules, home());
        this.stream = new ShellStream(sources());
    }

    /** The modules the jars on the class path declare under {@code META-INF/services}. */
    public static List<ShellModule> modulesOnClasspath() {
        return ServiceLoader.load(ShellModule.class).stream().map(ServiceLoader.Provider::get).toList();
    }

    public void mountOn(UiRouter router) {
        router.shell(appShell());
        router.handle(UiRoute.get(HOME), request -> UiResponse.html(document.html()));
        for (ShellModule module : modules) {
            for (UiEndpoints screens : module.screens()) {
                router.add(screens, frame());
            }
        }
        router.add(ShellStreamBinding.bind(new ShellStreamUiService(stream)));
    }

    /** The document a browser gets where it asks for a screen, also for one a controller of the host serves. */
    public UiAppShell appShell() {
        return (request, page) -> UiResponse.html(document.html());
    }

    /**
     * Puts the shell around a page. A module whose screens are mounted by a facade of their own hands that facade
     * this filter in place of returning the screens from {@link ShellModule#screens()}.
     */
    public UiFilter frame() {
        return frame;
    }

    private UiResponse framed(UiRequest request, UiHandler next) throws Exception {
        UiResponse response = next.handle(request);
        return response instanceof UiResponse.Page page
                ? UiResponse.page(layout.withLayout(page.page(), viewer(request.value(ShellViewer.class))))
                : response;
    }

    /** Installs what the modules bundle and the store does not have yet. */
    public void seed() {
        for (ShellModule module : modules) {
            for (InitialDataSet bundled : module.initialData()) {
                bundled.installer().install(InitialData.onClasspath(bundled.locationPattern()));
            }
        }
    }

    @Override
    public void close() {
        stream.close();
    }

    private String home() {
        return modules.stream().flatMap(module -> module.apps().stream()).findFirst()
                .orElseThrow(() -> new IllegalStateException("No module puts an application into the app bar")).home();
    }

    private List<StreamSource> sources() {
        return modules.stream().flatMap(module -> module.streamSources().stream()).toList();
    }

    private static ShellViewer viewer(ShellViewer onRequest) {
        if (onRequest == null) {
            throw new IllegalStateException("The host put no ShellViewer on the request");
        }
        return onRequest;
    }
}
