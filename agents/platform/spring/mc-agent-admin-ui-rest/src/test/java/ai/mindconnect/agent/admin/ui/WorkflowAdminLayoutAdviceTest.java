package ai.mindconnect.agent.admin.ui;

import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.agent.admin.ui.shell.BuildInfo;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiStack;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The advice wraps every page an admin controller returns with the app shell,
 * and it decides that on the body. It used to decide on the declared return
 * type — and a save that answers a page on success and a toast patch on a
 * stale version is declared {@code ResponseEntity<?>}, so the detail page
 * came back without the menu after every save of an agent, an LLM config or
 * a skill.
 */
class WorkflowAdminLayoutAdviceTest {

    private static WorkflowAdminLayoutAdvice advice() {
        return new WorkflowAdminLayoutAdvice(new AdminLayoutFactory(false,
                new BuildInfo(null, null, null, null), Optional.empty(), none(), none(), none(), none(),
                new BrandingProperties(), none(), none(), none(), none()));
    }

    /** An ObjectProvider with nothing in it. */
    private static <T> ObjectProvider<T> none() {
        return new ObjectProvider<>() {
            @Override public T getIfAvailable() { return null; }
            @Override public java.util.stream.Stream<T> stream() { return java.util.stream.Stream.empty(); }
            @Override public java.util.stream.Stream<T> orderedStream() { return java.util.stream.Stream.empty(); }
        };
    }

    @Test
    void every_handler_is_looked_at() {
        assertThat(advice().supports(null, null)).isTrue();
    }

    @Test
    void a_patch_passes_through_untouched() {
        UiPatch patch = UiPatch.of();

        Object out = advice().beforeBodyWrite(patch, null, null, null, null, null);

        assertThat(out).isSameAs(patch);
    }

    @Test
    void a_page_gets_the_shell() {
        UiPage page = UiPage.of("/admin/agents/a1", UiStack.of("body"));

        Object out = advice().beforeBodyWrite(page, null, null, null, null, null);

        assertThat(out).isInstanceOf(UiPage.class);
        assertThat(((UiPage) out).getNode().getId()).isEqualTo(WorkflowAdminLayoutAdvice.LAYOUT_ID);
    }

    @Test
    void a_page_that_opens_a_dialog_gets_the_shell_and_keeps_the_dialog() {
        UiPage page = UiPage.of("/admin/office/files", UiStack.of("folder"))
                .dialog(UiDialog.of("report.pdf", null, UiStack.of("file")));

        UiPage out = (UiPage) advice().beforeBodyWrite(page, null, null, null, null, null);

        assertThat(out.getNode().getId()).isEqualTo(WorkflowAdminLayoutAdvice.LAYOUT_ID);
        assertThat(out.getDialogs()).hasSize(1);
    }

    @Test
    void only_dialogs_pass_through_untouched() {
        UiPage page = UiPage.of("/admin/office/files", null).dialog(UiDialog.of("report.pdf", null, UiStack.of("file")));

        assertThat(advice().beforeBodyWrite(page, null, null, null, null, null)).isSameAs(page);
    }

    @Test
    void a_page_already_wrapped_is_left_alone() {
        UiPage page = UiPage.of("/admin/agents/a1", UiStack.of("body"));
        Object once = advice().beforeBodyWrite(page, null, null, null, null, null);

        Object twice = advice().beforeBodyWrite(once, null, null, null, null, null);

        assertThat(twice).isSameAs(once);
    }
}
