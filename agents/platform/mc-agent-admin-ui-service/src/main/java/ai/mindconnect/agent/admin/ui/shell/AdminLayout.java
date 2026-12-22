package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.agent.admin.ui.namespace.NamespaceListPage;
import ai.mindconnect.agent.admin.ui.route.NamespaceRoutes;
import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.ui.model.UiAppShell;
import ai.mindconnect.ui.model.UiHeader;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiMenuButton;
import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Admin shell: builds the header, side navigation and content of every admin page as a semantic-ui
 * app shell, per request.
 */
public final class AdminLayout {

    public static final String PROFILE_URL = "/admin/profile";

    private final String userName;
    private final boolean authEnabled;
    private final UiNode taskBadge;
    private UiNode notificationBell;
    private final UiPage.ActiveStream taskStream;
    private final AdminMenu menu;

    private NamespaceSwitch namespaceSwitch;
    private Brand brand = Brand.DEFAULT;

    public record Brand(String title, String logo, String href) {
        public static final Brand DEFAULT = new Brand(BrandingProperties.DEFAULT_TITLE,
                BrandingProperties.DEFAULT_LOGO, BrandingProperties.DEFAULT_LOGO_HREF);
    }

    public record NamespaceSwitch(String activeId, String activeLabel, List<Entry> entries) {
        public record Entry(String id, String label) {}
    }

    public AdminLayout(String userName, boolean authEnabled, UiNode taskBadge, UiPage.ActiveStream taskStream,
                       AdminMenu menu) {
        this.userName = userName;
        this.authEnabled = authEnabled;
        this.taskBadge = taskBadge;
        this.taskStream = taskStream;
        this.menu = menu;
    }

    public AdminLayout brand(Brand brand) {
        this.brand = brand == null ? Brand.DEFAULT : brand;
        return this;
    }

    public AdminLayout notifications(UiNode bell) {
        this.notificationBell = bell;
        return this;
    }

    public AdminLayout namespaces(NamespaceSwitch namespaceSwitch) {
        this.namespaceSwitch = namespaceSwitch;
        return this;
    }

    public UiPage withLayout(UiPage page) {
        UiAppShell shell = UiAppShell.of("admin-layout")
                .header(buildHeader())
                .menu(menu.render(page.getNavigate()))
                .content(page.getNode());

        UiPage out = UiPage.of(page.getNavigate(), shell);
        out.setToasts(page.getToasts());
        out.setDialogs(page.getDialogs());
        out.setActiveStreams(withTaskStream(page.getActiveStreams()));
        return out;
    }

    private List<UiPage.ActiveStream> withTaskStream(List<UiPage.ActiveStream> streams) {
        if (taskStream == null) return streams;
        List<UiPage.ActiveStream> out = streams == null ? new ArrayList<>() : new ArrayList<>(streams);
        boolean present = out.stream().anyMatch(s -> taskStream.getChannelId().equals(s.getChannelId()));
        if (!present) out.add(taskStream);
        return out;
    }

    private UiHeader buildHeader() {
        var header = UiHeader.of(brand.title()).brandHref(brand.href())
                .extrasOverflow(UiHeader.ExtrasOverflow.MENU);
        if (brand.logo() != null) {
            header.brandLogo(brand.logo());
        }

        if (taskStream != null) {
            UiStack live = UiStack.of(taskStream.getChannelId())
                    .direction(UiStack.Direction.HORIZONTAL).gap(0);
            live.withCssClass("user-stream-anchor");
            if (taskBadge != null) live.child(taskBadge);
            header.extra(live);
        } else if (taskBadge != null) {
            header.extra(taskBadge);
        }
        if (notificationBell != null) {
            header.extra(notificationBell);
        }
        if (namespaceSwitch != null) {
            UiMenuButton switcher = UiMenuButton.of("namespace-switch")
                    .label(namespaceSwitch.activeLabel()).icon("layers")
                    .variant(UiMenuButton.Variant.BUTTON).align(UiMenuButton.Align.END);
            for (NamespaceSwitch.Entry entry : namespaceSwitch.entries()) {
                boolean active = entry.id().equals(namespaceSwitch.activeId());
                switcher.item(UiMenuItem.of("namespace-switch-" + entry.id(), entry.label())
                        .icon(active ? "check" : "layers").selected(active)
                        .onClick(NamespaceRoutes.switchTo(entry.id())));
            }
            switcher.item(UiMenuItem.divider());
            switcher.item(UiMenuItem.of("namespace-new", "New namespace…").icon("add")
                    .onClick(NamespaceRoutes.newNamespace()));
            switcher.item(UiMenuItem.link("namespace-manage", "Namespaces & members", NamespaceListPage.NAVIGATE).icon("users"));
            header.extra(switcher);
        }
        if (authEnabled) {
            header.extra(UiLink.of("logout", "/admin/logout", "Logout"));
        }

        header.user(UiHeader.User.of(userName, initials(userName), PROFILE_URL));
        return header;
    }

    private static String initials(String name) {
        if (name == null || name.isBlank()) return "?";
        String[] parts = name.trim().split("[\\s_.-]+");
        if (parts.length >= 2 && !parts[0].isBlank() && !parts[1].isBlank()) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase();
        }
        return name.substring(0, Math.min(2, name.length())).toUpperCase();
    }
}
