/*
 * The theme picker in the header.
 *
 * The theme is a decision about this browser, not the account, so it lives
 * entirely on the client (localStorage plus a class on <html>), and the control
 * is injected rather than server-rendered. The markup is what UiMenuButton
 * renders, so it inherits its styling and positioning.
 *
 * The initial class is set by the inline script in index.html, before first
 * paint; this file owns the list of what is real.
 */
(function () {
    const STORAGE_KEY = "sui-theme";
    const THEMES = [
        { id: "clody",    label: "Clody",    hint: "Warm, one plane" },
        { id: "gipiti",   label: "Gipiti",   hint: "Neutral, two planes" },
        { id: "sorbet",   label: "Sorbet",   hint: "Pastels, light" },
        { id: "dark",     label: "Dark",     hint: "The framework's own dark" },
        { id: "amethyst", label: "Amethyst", hint: "Violet on a dark ground" },
        { id: "vscode-dark",  label: "VS Code Dark",          hint: "The editor's Dark Modern" },
        { id: "vscode-light", label: "VS Code Light",         hint: "The editor's Light Modern" },
        { id: "vscode-hc",    label: "VS Code High Contrast", hint: "Outlines on black" },
        { id: "compact",  label: "Compact",  hint: "The default, tighter" },
        { id: "default",  label: "Default",  hint: "The framework's own" },
    ];

    /**
     * What this host may pick from (<html data-theme-picker>,
     * mindconnect.branding.style-picker): "off", a space-separated list of ids,
     * or absent for every theme below. Fewer than two known ids is no choice,
     * so the control stays away.
     */
    function offered() {
        const configured = document.documentElement.dataset.themePicker;
        if (configured === "off") return [];
        if (!configured) return THEMES;
        const wanted = configured.trim().split(/\s+/);
        const themes = wanted
            .map((id) => THEMES.find((t) => t.id === id))
            .filter((t) => t !== undefined);
        return themes.length > 1 ? themes : [];
    }

    const PALETTE_ICON =
        '<svg class="sui-icon" aria-hidden="true">' +
        '<use href="/sui/icons.svg#palette"></use></svg>';

    function current() {
        let stored = null;
        try {
            stored = localStorage.getItem(STORAGE_KEY);
        } catch (e) {
            // Private mode, or storage disabled. The switch still works for
            // this page; it just will not be remembered.
        }
        if (stored && THEMES.some((t) => t.id === stored)) return stored;
        // Nothing remembered: the installation's default (<html data-default-theme>),
        // read from the same attribute the inline script applied, so the tick is on
        // the theme the page wears. An unknown id ticks nothing rather than the wrong one.
        var configured = document.documentElement.dataset.defaultTheme;
        if (configured) return configured;
        return "amethyst";
    }

    /** The one place the class is actually swapped. */
    function apply(theme) {
        THEMES.forEach((t) => {
            document.documentElement.classList.toggle(
                "sui-theme-" + t.id, t.id === theme && t.id !== "default");
        });
        try {
            localStorage.setItem(STORAGE_KEY, theme);
        } catch (e) {
            // See current(): not being remembered is survivable.
        }
    }

    function build(offer) {
        const active = current();
        const el = document.createElement("details");
        el.className = "sui-menu-button sui-menu-button--icon sui-menu-button--align-end sui-theme-switch";
        el.dataset.sui = "menu-button";
        el.innerHTML =
            '<summary class="sui-menu-button-trigger" role="button" aria-haspopup="menu"' +
            ' aria-expanded="false" aria-label="Theme">' +
            '<span class="sui-menu-button-glyph">' + PALETTE_ICON + "</span></summary>" +
            '<div class="sui-menu-button-popover" role="menu">' +
            offer.map((t) =>
                '<button type="button" class="sui-menu-button-item" role="menuitemradio"' +
                ' aria-checked="' + (t.id === active) + '" data-theme="' + t.id + '">' +
                '<span class="sui-menu-button-item-label">' + t.label + "</span>" +
                '<span class="sui-theme-switch-hint">' + t.hint + "</span>" +
                "</button>").join("") +
            "</div>";

        el.addEventListener("click", function (event) {
            const item = event.target.closest("[data-theme]");
            if (!item) return;
            event.preventDefault();
            apply(item.dataset.theme);
            el.querySelectorAll("[data-theme]").forEach((b) => {
                b.setAttribute("aria-checked", String(b === item));
            });
            el.open = false;   // the framework closes on a dispatch; there is none here
        });
        return el;
    }

    /**
     * First among the header's extras, so on a narrow screen it goes into the
     * "⋯" menu; without extras, ahead of the user widget.
     */
    function inject() {
        const offer = offered();
        if (offer.length === 0) return;
        const header = document.querySelector(".sui-header");
        if (!header || header.querySelector(".sui-theme-switch")) return;
        const extras = header.querySelector(".sui-header-right .sui-header-extras");
        const right = header.querySelector(".sui-header-right");
        const into = extras || right;
        if (!into) return;
        into.insertBefore(build(offer), into.firstChild);
    }

    // A re-rendered header comes back without the control; one coalesced watcher puts it back.
    let scheduled = false;
    function schedule() {
        if (scheduled) return;
        scheduled = true;
        // A timeout rather than requestAnimationFrame: rAF does not run in a
        // background tab, and a page opened in one would come up without the
        // switch and stay that way until it was looked at.
        setTimeout(function () {
            scheduled = false;
            inject();
        }, 0);
    }

    new MutationObserver(schedule).observe(document.documentElement, {
        childList: true,
        subtree: true,
    });

    document.addEventListener("DOMContentLoaded", schedule);
    schedule();
})();
