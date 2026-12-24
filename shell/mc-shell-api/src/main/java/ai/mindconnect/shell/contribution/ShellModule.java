package ai.mindconnect.shell.contribution;

import ai.mindconnect.ui.endpoint.UiEndpoints;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;

import java.util.List;
import java.util.Optional;

/**
 * What one application or feature adds to the shell, slot by slot. A slot a module leaves out stays empty, so a
 * module names only the places it lives in, and the shell knows no application: it is made of its modules.
 */
public interface ShellModule {

    String id();

    /** The applications this module puts into the app bar. */
    default List<ShellApp> apps() {
        return List.of();
    }

    /** The side navigation, each entry under the application it belongs to — its own or another module's. */
    default List<NavigationEntry> navigation(ShellViewer viewer) {
        return List.of();
    }

    /** The screens the shell mounts inside its frame. */
    default List<UiEndpoints> screens() {
        return List.of();
    }

    /**
     * Navigation the module builds itself for one of its applications, shown beneath the entries of
     * {@link #navigation}: groups, folds and entries that depend on the page, which a list of links cannot say.
     */
    default List<UiMenuItem> navigationItems(String app, String path, ShellViewer viewer) {
        return List.of();
    }

    /** The application a path belongs to, where neither a home nor a navigation link says so. */
    default Optional<String> appOf(String path) {
        return Optional.empty();
    }

    default List<UiNode> headerItems(ShellViewer viewer) {
        return List.of();
    }

    default List<UiNode> statusItems(ShellViewer viewer) {
        return List.of();
    }

    /** What the screen at {@code path} shows, where it is this module's screen and shows one thing. */
    default Optional<ShellSubject> subjectOf(String path) {
        return Optional.empty();
    }

    /** What this module offers to do with a subject, whichever module's screen shows it. */
    default List<UiAction> subjectActions(ShellSubject subject, ShellViewer viewer) {
        return List.of();
    }

    /** What this module knows about a subject, shown beside the screen of the module that owns it. */
    default List<SidePanel> sidePanels(ShellSubject subject, ShellViewer viewer) {
        return List.of();
    }

    /**
     * Streams of the module's own that every page listens to, beside the shell's. The browser hands a stream's
     * events to a page only while a node with the channel's id is on it, so one of the module's
     * {@link #headerItems} or {@link #statusItems} carries that id.
     */
    default List<UiPage.ActiveStream> pageStreams(ShellViewer viewer) {
        return List.of();
    }

    default List<StreamSource> streamSources() {
        return List.of();
    }

    /** Style sheets the module's screens need in the document, by address. */
    default List<String> stylesheets() {
        return List.of();
    }

    /**
     * Browser modules that prepare the renderer for the module's screens, by address. Each exports
     * {@code install(renderer, bus, main)}; the shell awaits them in turn before the first screen is rendered,
     * and one that fails stops the start, since a screen may rely on what it installs.
     */
    default List<String> installers() {
        return List.of();
    }

    /** Scripts the module's screens need in the document, by address; each is loaded once, deferred. */
    default List<String> scripts() {
        return List.of();
    }

    default List<InitialDataSet> initialData() {
        return List.of();
    }
}
