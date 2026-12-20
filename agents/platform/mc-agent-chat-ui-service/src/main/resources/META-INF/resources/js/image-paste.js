/**
 * Pasting an image into the chat composer attaches it to the chat.
 *
 * A screenshot or a copied picture arrives as a file on the clipboard; it is
 * posted to the chat's own upload, the one the "+" menu's "Add images" dialog
 * uses, and the UiPatch response redraws the composer with its new count.
 *
 * Text that lies on the clipboard beside the image (a selection copied from a
 * spreadsheet or a word processor) is pasted by the browser as always: the
 * image is attached, the text lands in the input, and both go with the message.
 */

/** The upload part of ChatFileUiService.attach. */
const PART = "chat-attach";

/** What a browser calls every pasted screenshot; attachments are told apart by name. */
const GENERIC_NAME = /^image\.[a-z0-9]+$/i;

function pastedImages(clipboard) {
    return Array.from((clipboard && clipboard.files) || []).filter(file => file.type.startsWith("image/"));
}

function named(file, index) {
    if (!GENERIC_NAME.test(file.name)) return file.name;
    const extension = file.name.slice(file.name.lastIndexOf("."));
    const stamp = new Date().toISOString().replace(/\D/g, "").slice(0, 17);
    return "pasted-" + stamp + (index ? "-" + (index + 1) : "") + extension;
}

/** The composer's form id is "chat-form-" and the session's id (ChatFormComponent). */
function uploadUrl(form) {
    const sessionId = form.id.slice("chat-form-".length);
    return "/chat/sessions/" + encodeURIComponent(sessionId) + "/chat-files";
}

export function installImagePaste(bus, fetcher) {
    async function attach(form, images) {
        const body = new FormData();
        images.forEach((file, index) => body.append(PART, file, named(file, index)));
        try {
            const response = await fetcher(uploadUrl(form), {
                method: "POST",
                headers: { Accept: "application/json" },
                body,
            });
            // A refusal carries its toast as a patch too (the upload limit).
            const patch = await response.json().catch(() => null);
            if (patch) bus.applyPatch(patch);
        } catch (e) {
            console.error("Attaching the pasted image failed", e);
        }
    }

    document.addEventListener("paste", (event) => {
        const area = event.target;
        if (!(area instanceof HTMLTextAreaElement)) return;
        const form = area.closest("form.chat-form");
        if (!form || !form.id.startsWith("chat-form-")) return;
        const images = pastedImages(event.clipboardData);
        if (images.length === 0) return;
        // Without text there is nothing left for the browser to paste.
        if (!Array.from(event.clipboardData.types || []).includes("text/plain")) event.preventDefault();
        void attach(form, images);
    });
}
