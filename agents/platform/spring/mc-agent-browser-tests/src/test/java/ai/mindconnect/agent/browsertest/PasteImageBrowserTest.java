package ai.mindconnect.agent.browsertest;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.options.AriaRole;

/** An image on the clipboard, pasted into the composer, is attached to the chat; text beside it is pasted as text. */
class PasteImageBrowserTest extends ChatInBrowser {

    /**
     * Fires the paste a browser fires for a copied picture: the clipboard holds a PNG under the name every
     * screenshot gets, and plain text beside it when asked for. Answers whether the page took the paste.
     */
    private static final String PASTE = """
            async (withText) => {
                const canvas = document.createElement('canvas');
                canvas.width = 4;
                canvas.height = 4;
                const png = await new Promise(done => canvas.toBlob(done, 'image/png'));
                const clipboard = new DataTransfer();
                clipboard.items.add(new File([png], 'image.png', { type: 'image/png' }));
                if (withText) clipboard.setData('text/plain', 'cells');
                const paste = new ClipboardEvent('paste',
                        { clipboardData: clipboard, bubbles: true, cancelable: true });
                document.querySelector('form.chat-form textarea').dispatchEvent(paste);
                return paste.defaultPrevented;
            }""";

    @Test
    void a_pasted_image_is_attached_and_the_draft_stays() {
        open(api.openSession(api.createAgent("paste-image")));
        composer().locator("textarea").fill("What is on this picture?");

        assertThat(paste(false)).isTrue();

        assertThat(attachedCount()).hasText("1");
        assertThat(page().getByText("File attached")).isVisible();
        assertThat(composer().locator("textarea")).hasValue("What is on this picture?");
    }

    @Test
    void a_second_pasted_image_does_not_replace_the_first() {
        open(api.openSession(api.createAgent("paste-two-images")));

        paste(false);
        assertThat(attachedCount()).hasText("1");
        paste(false);

        assertThat(attachedCount()).hasText("2");
    }

    @Test
    void an_image_with_text_beside_it_is_attached_and_the_text_is_left_to_the_browser() {
        open(api.openSession(api.createAgent("paste-text")));

        assertThat(paste(true)).isFalse();

        assertThat(attachedCount()).hasText("1");
    }

    @Test
    void a_pasted_image_stands_as_a_thumbnail_until_it_is_removed() {
        open(api.openSession(api.createAgent("paste-thumbnail")));
        paste(false);
        paste(false);
        assertThat(thumbnails()).hasCount(2);

        thumbnails().first().hover();
        thumbnails().first().getByRole(AriaRole.BUTTON).click();

        assertThat(thumbnails()).hasCount(1);
        assertThat(attachedCount()).hasText("1");
    }

    /** The images of the next message, above the composer's text. */
    private Locator thumbnails() {
        return composer().locator(".chat-image-preview");
    }

    private boolean paste(boolean withText) {
        return (Boolean) page().evaluate(PASTE, withText);
    }

    /** The count of attached files beside the composer's "+". */
    private Locator attachedCount() {
        return composer().locator(".chat-plus-count");
    }
}
