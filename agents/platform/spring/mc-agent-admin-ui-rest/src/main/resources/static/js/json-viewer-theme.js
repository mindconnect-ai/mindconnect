/*
 * The JSON viewer takes its colours from the active theme.
 *
 * <andypf-json-viewer> declares its base16 palette inside its own shadow root,
 * where app.css cannot reach it, so the palette is handed over as its `theme`
 * attribute. Colours are read off <html>, so a new theme needs no entry here.
 *
 * An attribute, not the .theme property: the component loads lazily, and a
 * property set before upgrade would shadow the setter; an attribute is replayed.
 */
(function () {
    const TAG = "andypf-json-viewer";

    function token(styles, name, fallback) {
        return styles.getPropertyValue("--sui-color-" + name).trim() || fallback;
    }

    /*
     * The comments are what the component does with each slot, not base16
     * convention — that is what decides which ones have to stay legible.
     * The fallbacks matter: the framework's own stylesheet uses
     * --sui-color-warning and --sui-color-success without defining them, so
     * on the default look those two arrive empty.
     */
    function palette() {
        const s = getComputedStyle(document.documentElement);
        const ink     = token(s, "code-fg", token(s, "text", "#383838"));
        const ground  = token(s, "code-bg", token(s, "surface", "#ffffff"));
        const border  = token(s, "border", "#d8d8d8");
        const primary = token(s, "primary", "#7cafc2");
        const success = token(s, "success", "#16a34a");
        return {
            base00: ground,                              // the slab behind everything
            base01: token(s, "surface-alt", ground),     // toolbar and search fill
            base02: border,                              // rules, indent guides, null pill
            base03: token(s, "border-strong", border),   // hovered borders
            base04: token(s, "text-muted", ink),         // item counts
            base05: ink,                                 // plain text, undefined
            base06: token(s, "text-body", ink),
            base07: token(s, "text-strong", ink),        // keys, colons, brackets
            base08: token(s, "danger", "#dc2626"),       // NaN
            base09: token(s, "warning", "#d97706"),      // strings, ellipsis
            base0A: token(s, "text-subtle", ink),        // null, regexp
            base0B: success,                             // floats
            base0C: primary,                             // numeric keys
            base0D: primary,                             // icons, dates, open arrow
            base0E: primary,                             // booleans, closed arrow
            base0F: success,                             // integers
        };
    }

    /** The palette as it is written to the attribute, or null before first run. */
    let current = null;

    function dress(el) {
        if (current !== null && el.getAttribute("theme") !== current) {
            el.setAttribute("theme", current);
        }
    }

    /** Recomputes the palette and, if the theme moved, repaints every viewer. */
    function refresh() {
        const next = JSON.stringify(palette());
        if (next === current) return;
        current = next;
        document.querySelectorAll(TAG).forEach(dress);
    }

    /*
     * Watches the theme class on <html> and viewers arriving in a re-render.
     * Straight from the observer callback, not a timeout, so the default
     * light slab is never painted for a frame.
     */
    new MutationObserver(function (records) {
        for (const record of records) {
            if (record.type === "attributes") {
                refresh();
                continue;
            }
            for (const node of record.addedNodes) {
                if (node.nodeType !== Node.ELEMENT_NODE) continue;
                if (node.matches(TAG)) dress(node);
                node.querySelectorAll(TAG).forEach(dress);
            }
        }
    }).observe(document.documentElement, {
        childList: true,
        subtree: true,
        attributes: true,
        attributeFilter: ["class"],
    });

    refresh();
})();
