package ai.mindconnect.shell.frame;

import ai.mindconnect.shell.contribution.NavigationEntry;
import ai.mindconnect.shell.contribution.ShellApp;
import ai.mindconnect.shell.contribution.ShellModule;
import ai.mindconnect.shell.contribution.ShellSubject;
import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.shell.contribution.SidePanel;
import ai.mindconnect.shell.identity.AccountUiService;
import ai.mindconnect.shell.stream.ShellStream;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiAppShell;
import ai.mindconnect.ui.model.UiHeader;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiMenu;
import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * The frame around a screen, built per request from what the modules contribute: the app bar and the header items,
 * the navigation of the application the screen belongs to, the panels and actions other modules add to what the
 * screen shows, and the status bar.
 */
public final class ShellLayout {

    public static final String LAYOUT_ID = "shell";
    public static final String NAVIGATION_ID = "shell-navigation";
    public static final String SIDE_ID = "shell-side";
    public static final String STATUS_ID = "shell-status";
    public static final String SIGN_OUT_ID = "shell-sign-out";

    private final ShellHost host;
    private final List<ShellModule> modules;

    public ShellLayout(ShellHost host, List<ShellModule> modules) {
        this.host = host;
        this.modules = List.copyOf(modules);
    }

    public UiPage withLayout(UiPage page, ShellViewer viewer) {
        String path = page.getNavigate() == null ? "" : page.getNavigate();
        List<ShellApp> apps = contributed(ShellModule::apps);
        List<NavigationEntry> navigation = contributed(module -> module.navigation(viewer));
        String activeApp = modules.stream().map(module -> module.appOf(path)).flatMap(Optional::stream).findFirst()
                .orElseGet(() -> activeApp(apps, navigation, path));

        UiAppShell frame = UiAppShell.of(LAYOUT_ID)
                .header(header(apps, activeApp, viewer))
                .menu(menu(navigation, activeApp, path, viewer))
                .content(content(page.getNode(), path, viewer))
                .footer(statusBar(viewer));
        UiPage framed = UiPage.of(page.getNavigate(), frame);
        framed.setToasts(page.getToasts());
        framed.setDialogs(page.getDialogs());
        framed.setActiveStreams(withStreamsOfTheFrame(page.getActiveStreams(), viewer));
        return framed;
    }

    /** The application of the longest home or navigation link the path starts with; the first one where none does. */
    static String activeApp(List<ShellApp> apps, List<NavigationEntry> navigation, String path) {
        Map<String, String> appOfLink = new LinkedHashMap<>();
        apps.forEach(app -> appOfLink.putIfAbsent(app.home(), app.id()));
        navigation.forEach(entry -> appOfLink.putIfAbsent(entry.href(), entry.app()));
        return appOfLink.entrySet().stream()
                .filter(link -> path.startsWith(link.getKey()))
                .max(Comparator.comparingInt(link -> link.getKey().length()))
                .map(Map.Entry::getValue)
                .orElseGet(() -> apps.isEmpty() ? null : apps.get(0).id());
    }

    private UiHeader header(List<ShellApp> apps, String activeApp, ShellViewer viewer) {
        ShellBranding branding = host.branding();
        UiHeader header = UiHeader.of(branding.title()).brandHref(Shell.HOME)
                .extrasOverflow(UiHeader.ExtrasOverflow.MENU);
        if (branding.logo() != null) header.brandLogo(branding.logo());
        for (ShellApp app : apps) {
            UiLink link = UiLink.of("shell-app-" + app.id(), app.home(), app.label());
            if (app.icon() != null) link.icon(app.icon());
            link.withCssClass(app.id().equals(activeApp) ? "shell-app active" : "shell-app");
            header.extra(link);
        }
        contributed(module -> module.headerItems(viewer)).forEach(header::extra);
        // The browser hands a stream's events to a page only while a node with the channel's id is on it.
        header.extra(UiStack.of(ShellStream.CHANNEL_ID).gap(0));
        if (host.signInRequired()) {
            header.extra(UiLink.of(SIGN_OUT_ID, Shell.SIGN_OUT, "Sign out"));
        }
        header.user(UiHeader.User.of(viewer.name(), viewer.name().substring(0, 1).toUpperCase(),
                AccountUiService.PAGE));
        return header;
    }

    private UiMenu menu(List<NavigationEntry> navigation, String activeApp, String path, ShellViewer viewer) {
        UiMenu menu = UiMenu.of(NAVIGATION_ID, null).mode(UiMenu.Mode.RESPONSIVE);
        navigation.stream().filter(entry -> entry.app().equals(activeApp)).forEach(entry -> {
            UiMenuItem item = UiMenuItem.link("shell-nav-" + entry.id(), entry.label(), entry.href())
                    .selected(path.startsWith(entry.href()));
            if (entry.icon() != null) item.icon(entry.icon());
            menu.item(item);
        });
        if (activeApp != null) {
            contributed(module -> module.navigationItems(activeApp, path, viewer)).forEach(menu::item);
        }
        return menu;
    }

    private UiNode content(UiNode screen, String path, ShellViewer viewer) {
        Optional<ShellSubject> subject = modules.stream()
                .map(module -> module.subjectOf(path)).flatMap(Optional::stream).findFirst();
        if (subject.isEmpty()) return screen;
        List<UiAction> actions = contributed(module -> module.subjectActions(subject.get(), viewer));
        List<SidePanel> panels = contributed(module -> module.sidePanels(subject.get(), viewer));
        if (actions.isEmpty() && panels.isEmpty()) return screen;

        UiStack side = UiStack.of(SIDE_ID);
        side.withCssClass("shell-side");
        if (!actions.isEmpty()) {
            UiStack actionBar = UiStack.of("shell-subject-actions").direction(UiStack.Direction.HORIZONTAL);
            actions.forEach(actionBar::child);
            side.child(actionBar);
        }
        for (SidePanel panel : panels) {
            UiText title = UiText.of(panel.id() + "-title", panel.title());
            title.withCssClass("shell-side-title");
            side.child(UiStack.of(panel.id()).child(title).child(panel.content()));
        }
        UiStack main = UiStack.of("shell-screen").child(screen);
        main.withCssClass("shell-screen");
        UiStack beside = UiStack.of("shell-main").direction(UiStack.Direction.HORIZONTAL).child(main).child(side);
        beside.withCssClass("shell-main");
        return beside;
    }

    private UiNode statusBar(ShellViewer viewer) {
        List<UiNode> items = contributed(module -> module.statusItems(viewer));
        if (items.isEmpty()) return null;
        UiStack bar = UiStack.of(STATUS_ID).direction(UiStack.Direction.HORIZONTAL);
        bar.withCssClass("shell-status");
        items.forEach(bar::child);
        return bar;
    }

    private List<UiPage.ActiveStream> withStreamsOfTheFrame(List<UiPage.ActiveStream> ofThePage, ShellViewer viewer) {
        List<UiPage.ActiveStream> all = ofThePage == null ? new ArrayList<>() : new ArrayList<>(ofThePage);
        Stream.concat(contributed(module -> module.pageStreams(viewer)).stream(), Stream.of(UiPage.ActiveStream.of(
                        ShellStream.CHANNEL_ID, ShellStream.STREAM_URL, "Live updates", Shell.HOME)))
                .filter(stream -> all.stream().noneMatch(listed -> listed.getChannelId().equals(stream.getChannelId())))
                .forEach(all::add);
        return all;
    }

    private <T> List<T> contributed(Function<ShellModule, List<T>> slot) {
        return modules.stream().flatMap(module -> slot.apply(module).stream()).toList();
    }
}
