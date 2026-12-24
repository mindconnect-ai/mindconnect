package ai.mindconnect.shell.frame;

import ai.mindconnect.shell.contribution.NavigationEntry;
import ai.mindconnect.shell.contribution.ShellApp;
import ai.mindconnect.shell.contribution.ShellModule;
import ai.mindconnect.shell.contribution.ShellSubject;
import ai.mindconnect.shell.contribution.ShellViewer;
import ai.mindconnect.shell.contribution.SidePanel;
import ai.mindconnect.shell.stream.ShellStream;
import ai.mindconnect.ui.model.UiAppShell;
import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;
import ai.mindconnect.ui.model.UiText;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class ShellLayoutTest {

    private static final ShellViewer VIEWER = new ShellViewer("ada", "Ada");

    /** An application with one screen per record: {@code /shop/orders/<id>} shows the order of that id. */
    private static final ShellModule SHOP = new ShellModule() {
        @Override
        public String id() {
            return "shop";
        }

        @Override
        public List<ShellApp> apps() {
            return List.of(new ShellApp("shop", "Shop", null, "/shop/orders"));
        }

        @Override
        public List<NavigationEntry> navigation(ShellViewer viewer) {
            return List.of(new NavigationEntry("shop", "orders", "Orders", "/shop/orders", null));
        }

        @Override
        public Optional<ShellSubject> subjectOf(String path) {
            return path.startsWith("/shop/orders/")
                    ? Optional.of(new ShellSubject("shop.order", path.substring("/shop/orders/".length())))
                    : Optional.empty();
        }
    };

    /** An application of its own that also has something to say about the orders of the shop. */
    private static final ShellModule NOTES = new ShellModule() {
        @Override
        public String id() {
            return "notes";
        }

        @Override
        public List<ShellApp> apps() {
            return List.of(new ShellApp("notes", "Notes", null, "/notes"));
        }

        @Override
        public List<NavigationEntry> navigation(ShellViewer viewer) {
            return List.of(new NavigationEntry("notes", "all", "All notes", "/notes", null));
        }

        @Override
        public List<SidePanel> sidePanels(ShellSubject subject, ShellViewer viewer) {
            return subject.is("shop.order")
                    ? List.of(new SidePanel("notes-panel", "Notes", UiText.of("notes-of", "Notes of " + subject.id())))
                    : List.of();
        }
    };

    private static final ShellBranding ACME = new ShellBranding("Acme", null);

    private final ShellLayout layout = new ShellLayout(new ShellHost(ACME, ShellHost.SignIn.NONE, Optional.empty()), List.of(SHOP, NOTES));

    @Test
    void theNavigationIsThatOfTheApplicationTheScreenBelongsTo() {
        assertThat(navigationOf("/shop/orders")).containsExactly("Orders");
        assertThat(navigationOf("/notes")).containsExactly("All notes");
    }

    @Test
    void theFirstApplicationIsActiveWhereNoLinkLeadsToTheScreen() {
        assertThat(navigationOf("/elsewhere")).containsExactly("Orders");
    }

    @Test
    void anotherModulesPanelStandsBesideTheScreenThatShowsItsSubject() {
        UiNode content = framed("/shop/orders/42").getContent();

        assertThat(content).isInstanceOf(UiStack.class);
        UiStack side = (UiStack) ((UiStack) content).getChildren().get(1);
        assertThat(side.getId()).isEqualTo(ShellLayout.SIDE_ID);
        assertThat(side.getChildren()).extracting(UiNode::getId).containsExactly("notes-panel");
    }

    @Test
    void aScreenWithoutASubjectIsShownAsItIs() {
        UiText screen = UiText.of("screen", "the screen");

        assertThat(framed("/shop/orders", screen).getContent()).isSameAs(screen);
    }

    @Test
    void everyPageNamesTheShellStream() {
        UiPage page = layout.withLayout(UiPage.of("/notes", UiText.of("screen", "the screen")), VIEWER);

        assertThat(page.getActiveStreams()).extracting(UiPage.ActiveStream::getChannelId)
                .containsExactly(ShellStream.CHANNEL_ID);
    }

    @Test
    void signingOutIsOfferedOnlyWherePeopleSignIn() {
        ShellLayout signedIn = new ShellLayout(new ShellHost(ACME, ShellHost.SignIn.REQUIRED, Optional.empty()), List.of(SHOP));
        UiPage page = UiPage.of("/shop/orders", UiText.of("screen", "the screen"));

        assertThat(headerIds(signedIn.withLayout(page, VIEWER))).contains(ShellLayout.SIGN_OUT_ID);
        assertThat(headerIds(layout.withLayout(page, VIEWER))).doesNotContain(ShellLayout.SIGN_OUT_ID);
    }

    private static List<String> headerIds(UiPage framed) {
        return ((UiAppShell) framed.getNode()).getHeader().getExtras().stream().map(UiNode::getId).toList();
    }

    private List<String> navigationOf(String path) {
        return framed(path).getMenu().getItems().stream().map(UiMenuItem::getLabel).toList();
    }

    private UiAppShell framed(String path) {
        return framed(path, UiText.of("screen", "the screen"));
    }

    private UiAppShell framed(String path, UiNode screen) {
        return (UiAppShell) layout.withLayout(UiPage.of(path, screen), VIEWER).getNode();
    }
}
