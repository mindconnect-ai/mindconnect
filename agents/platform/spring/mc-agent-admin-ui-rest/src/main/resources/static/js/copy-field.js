// "Copy" beside a field: puts the field's value on the clipboard.
//
// semantic-ui has no clipboard behaviour. The text is selected as well, so the
// value is at hand where the clipboard API is unavailable (plain http off localhost).

/** Registers the "mc-copy-field" client handler on the event bus. */
export function installCopyField(bus) {
    bus.registerClientHandler("mc-copy-field", async (ctx) => {
        const input = ctx.sourceElement?.closest(".sui-field")?.querySelector("input, textarea");
        if (!input) {
            console.warn("mc-copy-field: no field around the clicked element", ctx.sourceElement);
            return null;
        }
        input.focus();
        input.select();

        let copied = false;
        if (navigator.clipboard && window.isSecureContext) {
            try {
                await navigator.clipboard.writeText(input.value);
                copied = true;
            } catch {
                // denied or unavailable: fall back below
            }
        }
        if (!copied) {
            try {
                copied = document.execCommand("copy");
            } catch {
                copied = false;
            }
        }

        return {
            patches: [],
            toasts: [copied
                ? { level: "SUCCESS", title: "Copied", message: "The value is on the clipboard.", durationMs: 2500 }
                : { level: "WARN", title: "Not copied", message: "The browser refused — the value is selected, copy it with Ctrl+C / ⌘C.", durationMs: 5000 }],
        };
    });
}
