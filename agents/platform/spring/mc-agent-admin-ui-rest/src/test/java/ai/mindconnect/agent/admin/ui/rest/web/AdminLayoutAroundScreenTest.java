package ai.mindconnect.agent.admin.ui.rest.web;

import ai.mindconnect.agent.admin.ui.AdminLayoutFactory;
import ai.mindconnect.ui.endpoint.UiSession;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the layout filter of the admin UI lays around a screen's answer — the workflow screens' among them — is
 * decided on the page: a page gets the app shell once, a page that only opens dialogs passes through.
 */
class AdminLayoutAroundScreenTest {

    private static UiPage wrap(UiPage page) {
        return new PlainAdminLayoutFactory().wrap(page, UiSession.inMemory());
    }

    @Test
    void a_page_gets_the_shell() {
        UiPage page = UiPage.of("/admin/agents/a1", UiStack.of("body"));

        assertThat(wrap(page).getNode().getId()).isEqualTo(AdminLayoutFactory.LAYOUT_ID);
    }

    @Test
    void a_page_that_opens_a_dialog_gets_the_shell_and_keeps_the_dialog() {
        UiPage page = UiPage.of("/admin/office/files", UiStack.of("folder"))
                .dialog(UiDialog.of("report.pdf", null, UiStack.of("file")));

        UiPage out = wrap(page);

        assertThat(out.getNode().getId()).isEqualTo(AdminLayoutFactory.LAYOUT_ID);
        assertThat(out.getDialogs()).hasSize(1);
    }

    @Test
    void only_dialogs_pass_through_untouched() {
        UiPage page = UiPage.of("/admin/office/files", null).dialog(UiDialog.of("report.pdf", null, UiStack.of("file")));

        assertThat(wrap(page)).isSameAs(page);
    }

    @Test
    void a_page_already_wrapped_is_left_alone() {
        UiPage page = UiPage.of("/admin/agents/a1", UiStack.of("body"));
        UiPage once = wrap(page);

        UiPage twice = wrap(once);

        assertThat(twice).isSameAs(once);
    }
}
