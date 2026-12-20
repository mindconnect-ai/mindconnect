/*
 * Two states for the chat's history, not three.
 *
 * The menu renderer cycles expanded → rail → hidden; for a chat a rail of
 * icons serves neither picking a conversation nor reading one. So the chat's
 * toggle is handled here, in the capture phase, before the framework's click
 * handler sees it; everything else about the menu stays the framework's.
 */
(function () {
    const MENU_ID = "chat-menu";
    // A host that lists the chats itself has the rows in its own navigation.
    const HOST_MENU_ID = "app-menu";
    const STATES = ["expanded", "rail", "hidden"];

    function isHistoryRow(row) {
        const id = row.dataset.id || "";
        return id.startsWith("chat-") && id !== "chat-new";
    }

    /** The history rows of the host's navigation, or else of the chat's own drawer. */
    function historyRows() {
        for (const menuId of [HOST_MENU_ID, MENU_ID]) {
            const menu = document.getElementById(menuId);
            const rows = menu ? Array.from(menu.querySelectorAll("li.sui-menu-item")).filter(isHistoryRow) : [];
            if (rows.length > 0) return rows;
        }
        return [];
    }

    function apply(menu, state) {
        STATES.forEach((s) => menu.classList.toggle("sui-menu--" + s, s === state));
        menu.dataset.menuState = state;
        const toggle = menu.querySelector(".sui-menu-toggle");
        if (toggle) toggle.setAttribute("aria-expanded", String(state !== "hidden"));
        const header = document.querySelector('[data-menu-toggle="' + MENU_ID + '"]');
        if (header) header.setAttribute("aria-expanded", String(state !== "hidden"));
    }

    /*
     * The menu renderer has no slot for row actions, so each row gets a
     * UiMenuButton built here in the framework's own markup; its entries carry
     * data-trigger, so the event bus dispatches them like any other action.
     */
    const MORE_SVG =
        '<svg viewBox="0 0 24 24" width="16" height="16" aria-hidden="true">' +
        '<circle cx="5" cy="12" r="1.6" fill="currentColor"/>' +
        '<circle cx="12" cy="12" r="1.6" fill="currentColor"/>' +
        '<circle cx="19" cy="12" r="1.6" fill="currentColor"/></svg>';

    function trigger(method, url) {
        return JSON.stringify({ url: url, method: method, behavior: "APPLY_RESPONSE" });
    }

    function buildRowMenu(sessionId) {
        const el = document.createElement("details");
        el.className =
            "sui-menu-button sui-menu-button--icon sui-menu-button--align-end chat-row-menu";
        el.dataset.sui = "menu-button";
        el.innerHTML =
            '<summary class="sui-menu-button-trigger" role="button" aria-haspopup="menu"' +
            ' aria-expanded="false" aria-label="Chat actions">' +
            '<span class="sui-menu-button-glyph">' + MORE_SVG + "</span></summary>" +
            '<div class="sui-menu-button-popover" role="menu">' +
            '<button type="button" class="sui-menu-button-item" role="menuitem"' +
            " data-trigger='" + trigger("GET", "/chat/sessions/" + sessionId + "/rename") + "'>" +
            '<span class="sui-menu-button-item-label">Rename</span></button>' +
            '<button type="button" class="sui-menu-button-item" role="menuitem"' +
            " data-trigger='" + trigger("GET", "/chat/sessions/" + sessionId + "/section") + "'>" +
            '<span class="sui-menu-button-item-label">Move to section…</span></button>' +
            '<button type="button" class="sui-menu-button-item is-danger" role="menuitem"' +
            " data-trigger='" + trigger("POST", "/chat/sessions/" + sessionId + "/delete") + "'" +
            ' data-confirm="Delete this chat and its whole conversation?">' +
            '<span class="sui-menu-button-item-label">Delete</span></button>' +
            "</div>";
        return el;
    }

    /*
     * The drawer's close button: UiAppShell renders the drawer without its
     * own toggle, so it is built here in the framework's icon-button markup
     * and re-added whenever the menu is re-rendered.
     */
    function addDrawerClose() {
        const menu = document.getElementById(MENU_ID);
        if (!menu) return;
        const head = menu.querySelector(".sui-menu-head");
        if (!head || head.querySelector(".chat-drawer-close")) return;
        const button = document.createElement("button");
        button.type = "button";
        button.className = "sui-icon-btn sui-icon-btn--secondary chat-drawer-close";
        button.setAttribute("aria-label", "Close");
        // The mirror twin of the panel-left-open that opened the drawer.
        button.innerHTML =
            '<svg class="sui-icon" width="18" height="18" aria-hidden="true">' +
            '<use href="/sui/icons.svg#panel-left-close"></use></svg>';
        button.addEventListener("click", function (event) {
            event.preventDefault();
            event.stopPropagation();
            apply(menu, "hidden");
        });
        head.appendChild(button);
    }

    /*
     * The badge words match ChatShellComponent. The menu renderer has no slot
     * for a class on the row, so the state is read off the badge and turned
     * into one here for the stylesheet.
     */
    const BADGE_RUNNING = "running";
    const BADGE_NEEDS_APPROVAL = "needs approval";
    const BADGE_NEEDS_INPUT = "needs input";
    // A chat started elsewhere that this browser has not opened yet.
    const BADGE_NEW = "new";

    function markRow(row) {
        const badge = row.querySelector(".sui-menu-badge");
        const text = badge ? badge.textContent.trim() : "";
        row.classList.toggle("is-running", text === BADGE_RUNNING);
        // Waiting for an approval or for an answer: both ask the user, and look alike.
        row.classList.toggle("needs-input", text === BADGE_NEEDS_APPROVAL || text === BADGE_NEEDS_INPUT);
        row.classList.toggle("is-new", text === BADGE_NEW);
        // Remembered on the row: a turn in the chat replaces the badge for a
        // while, and "new" has to come back when it ends.
        if (text === BADGE_NEW) row.dataset.unseen = "1";
    }

    function setBadge(row, text) {
        let badge = row.querySelector(".sui-menu-badge");
        if (!badge) {
            badge = document.createElement("span");
            badge.className = "sui-menu-badge";
            const link = row.querySelector(".sui-menu-link");
            (link || row).appendChild(badge);
        }
        badge.textContent = text;
        markRow(row);
    }

    /*
     * A chat started elsewhere has no row until the next render; it gets one
     * now, cloned from a server-rendered row so the markup is the framework's.
     */
    function addNewRow(sessionId) {
        const rows = historyRows().filter((r) => r.querySelector("a.sui-menu-link"));
        if (rows.length === 0) return null; // nothing to model the row on; the next render shows it
        const row = rows[0].cloneNode(true);
        row.id = "chat-" + sessionId;
        row.dataset.id = "chat-" + sessionId;
        row.classList.remove("is-running", "needs-input", "is-new", "chat-row");
        Array.from(row.classList).filter((c) => /active|selected/.test(c)).forEach((c) => row.classList.remove(c));
        row.querySelector(".chat-row-menu")?.remove();
        const link = row.querySelector("a.sui-menu-link");
        const href = "/chat/sessions/" + sessionId;
        link.setAttribute("href", href);
        if (link.hasAttribute("data-href")) link.setAttribute("data-href", href);
        link.removeAttribute("aria-current");
        const label = row.querySelector(".sui-menu-label");
        if (label) label.textContent = "New chat";
        const tip = row.querySelector(".sui-menu-tip");
        if (tip) tip.textContent = "New chat";
        // Among the recent chats, never inside a section: nobody filed it yet.
        const recent = rows.find((r) => !r.closest(".sui-menu-sublist"));
        if (recent) {
            recent.parentNode.insertBefore(row, recent);
        } else {
            const sections = document.querySelectorAll(SECTION_SELECTOR);
            sections[sections.length - 1].after(row);
        }
        setBadge(row, BADGE_NEW);
        return row;
    }

    /** One event of the user's stream, applied to the row it concerns. */
    function applyUserEvent(event) {
        if (!event || !event.sessionId) return;
        const row = document.getElementById("chat-" + event.sessionId);
        if (!row) {
            // A session a feature opened for itself has a type of its own.
            if (event.type === "session_started"
                && (!event.sessionType || event.sessionType === "chat")) addNewRow(event.sessionId);
            return;
        }
        switch (event.type) {
            case "session_status":
                if (event.status === "needs_approval") setBadge(row, BADGE_NEEDS_APPROVAL);
                else if (event.status === "needs_input") setBadge(row, BADGE_NEEDS_INPUT);
                else if (event.status === "busy") setBadge(row, BADGE_RUNNING);
                else setBadge(row, row.dataset.unseen ? BADGE_NEW : "now");
                break;
            case "session_deleted":
                row.remove();
                break;
            case "session_titled": {
                const label = row.querySelector(".sui-menu-label");
                if (label && event.title) label.textContent = event.title;
                const tip = row.querySelector(".sui-menu-tip");
                if (tip && event.title) tip.textContent = event.title;
                break;
            }
            default:
                break;
        }
    }

    document.addEventListener("mc-user-event", (e) => applyUserEvent(e.detail));

    /*
     * Which sections are folded shut is the browser's to remember: the server
     * sends every section open, and a patch or a reload must not undo a fold.
     */
    const SECTION_SELECTOR = "li.sui-menu-item[data-id^='chatsection-']";
    const FOLDED_KEY = "chat.sections.folded";

    function foldedSections() {
        try {
            return new Set(JSON.parse(localStorage.getItem(FOLDED_KEY) || "[]"));
        } catch (e) {
            return new Set();
        }
    }

    function foldSections() {
        const folded = foldedSections();
        document.querySelectorAll(SECTION_SELECTOR).forEach((section) => {
            const group = section.querySelector(":scope > details");
            if (group) group.open = !folded.has(section.dataset.id);
        });
    }

    // The click, not "toggle": a section drawn open fires that as well, and
    // would be taken for the person's own unfolding.
    document.addEventListener("click", function (event) {
        const summary = event.target.closest && event.target.closest(SECTION_SELECTOR + " > details > summary");
        if (!summary) return;
        const group = summary.parentNode;
        const id = group.parentNode.dataset.id;
        setTimeout(function () {
            const folded = foldedSections();
            if (group.open) folded.delete(id);
            else folded.add(id);
            try {
                localStorage.setItem(FOLDED_KEY, JSON.stringify(Array.from(folded)));
            } catch (e) {
                // Private mode: the fold lasts as long as the page.
            }
        }, 0);
    });

    /** The menu of a section: beside its name, outside the summary, so opening it does not fold the section. */
    function buildSectionMenu(sectionId) {
        const el = document.createElement("details");
        el.className =
            "sui-menu-button sui-menu-button--icon sui-menu-button--align-end chat-row-menu chat-section-menu";
        el.dataset.sui = "menu-button";
        el.innerHTML =
            '<summary class="sui-menu-button-trigger" role="button" aria-haspopup="menu"' +
            ' aria-expanded="false" aria-label="Section actions">' +
            '<span class="sui-menu-button-glyph">' + MORE_SVG + "</span></summary>" +
            '<div class="sui-menu-button-popover" role="menu">' +
            '<button type="button" class="sui-menu-button-item" role="menuitem"' +
            " data-trigger='" + trigger("GET", "/chat/sections/" + sectionId + "/rename") + "'>" +
            '<span class="sui-menu-button-item-label">Rename section</span></button>' +
            "</div>";
        return el;
    }

    /** Gives every history row and section its menu; runs again after each patch. */
    function decorateRows() {
        foldSections();
        document.querySelectorAll(SECTION_SELECTOR).forEach((section) => {
            if (section.querySelector(":scope > .chat-section-menu")) return;
            section.classList.add("chat-section");
            section.appendChild(buildSectionMenu(section.dataset.id));
        });
        document.querySelectorAll("#" + HOST_MENU_ID + " li.sui-menu-item, #" + MENU_ID + " li.sui-menu-item")
            .forEach((row) => {
                if (!isHistoryRow(row)) return;
                markRow(row);
                if (row.querySelector(".chat-row-menu")) return;
                row.classList.add("chat-row");
                row.appendChild(buildRowMenu(row.dataset.id.slice("chat-".length)));
            });
    }

    /*
     * The framework's field template drops the placeholder on a textarea, so
     * it is read back out of the form's node JSON and set on the element.
     *
     * Delete this the day field.hbs renders placeholder on <textarea>: the
     * server side needs no change, the attribute simply arrives on its own.
     */
    function applyPlaceholder() {
        document.querySelectorAll("form.chat-form[data-node]").forEach(function (form) {
            const area = form.querySelector("textarea");
            if (!area || area.placeholder) return;
            let node;
            try {
                node = JSON.parse(form.dataset.node);
            } catch (e) {
                return;
            }
            const field = (node.fields || []).find(function (f) { return f.id === area.name; });
            if (field && field.placeholder) area.placeholder = field.placeholder;
        });
    }

    /*
     * A node that asks for something once it is on screen (the tool picker's
     * connection check): the server renders it hidden, with its request as
     * the click, and it is clicked here once. A redraw brings a new one.
     */
    function fireAutoloads() {
        document.querySelectorAll(".chat-autoload:not([data-fired])").forEach(function (el) {
            el.dataset.fired = "1";
            el.click();
        });
    }

    /*
     * The rows are decorated after every render, a burst of mutations
     * coalesced into one pass by the flag: a streaming turn patches the
     * message list many times a second.
     */
    let scheduled = false;
    function schedule() {
        if (scheduled) return;
        scheduled = true;
        // A timeout, not requestAnimationFrame: rAF does not run in a hidden tab.
        setTimeout(function () {
            scheduled = false;
            applyPlaceholder();
            addDrawerClose();
            decorateRows();
            fireAutoloads();
        }, 0);
    }

    // The document: the SPA re-renders inside its mount, and the mount itself
    // need not survive, so an observer anchored lower goes deaf.
    new MutationObserver(schedule).observe(document.documentElement, {
        childList: true,
        subtree: true,
    });

    document.addEventListener("DOMContentLoaded", schedule);
    schedule();

    document.addEventListener(
        "click",
        function (event) {
            // The framework's toggle and the header button; whether a drawer
            // is open is client state. By id: an icon action carries no cssClass.
            const button = event.target.closest(
                '[data-menu-toggle="' + MENU_ID + '"], #chat-history');
            if (!button) return;
            const menu = document.getElementById(MENU_ID);
            if (!menu) return;

            event.preventDefault();
            event.stopPropagation();
            apply(menu, menu.dataset.menuState === "hidden" ? "expanded" : "hidden");
        },
        true
    );

    /*
     * The composer clears itself on send: the server cannot, since the
     * renderer keeps the value of the focused control. The event bus listens
     * below the document and reads the form synchronously, so the text is in
     * the request before the event bubbles up here. Only a real send clears:
     * Send, or while a turn runs "Send after this turn".
     */
    function clearComposer(form) {
        if (!form) return;
        const area = form.querySelector("textarea");
        if (area) area.value = "";
    }

    // Enter in the textarea: the bus turns it into a submit of the form.
    document.addEventListener("submit", function (event) {
        const form = event.target;
        if (!(form instanceof HTMLFormElement) || !form.classList.contains("chat-form")) return;
        const send = form.querySelector('[data-action="send"]');
        if (!send || send.disabled) return;
        clearComposer(form);
    });

    // A click on Send itself, or on "Send after this turn".
    document.addEventListener("click", function (event) {
        const send = event.target.closest
            && event.target.closest('form.chat-form [data-action="send"], form.chat-form [data-action="queue"]');
        if (!send || send.disabled) return;
        clearComposer(send.closest("form.chat-form"));
    });

    /*
     * Alt+Enter while a turn runs sends the message for after the turn rather
     * than into it. The bus submits on every Enter but Shift+Enter, so this
     * runs first, in the capture phase, and clicks "Send after this turn".
     */
    window.addEventListener(
        "keydown",
        function (event) {
            if (event.key !== "Enter" || !event.altKey || event.isComposing) return;
            const area = event.target;
            if (!(area instanceof HTMLTextAreaElement)) return;
            const queue = area.closest("form.chat-form--streaming")?.querySelector('[data-action="queue"]');
            if (!queue || queue.disabled) return;
            event.preventDefault();
            event.stopPropagation();
            if (area.value.trim()) queue.click();
        },
        true
    );

    // Clicking the scrim closes it, the way any drawer does.
    document.addEventListener(
        "click",
        function (event) {
            if (!event.target.classList.contains("sui-menu-backdrop")) return;
            const menu = document.getElementById(MENU_ID);
            if (menu) apply(menu, "hidden");
        },
        true
    );
})();
