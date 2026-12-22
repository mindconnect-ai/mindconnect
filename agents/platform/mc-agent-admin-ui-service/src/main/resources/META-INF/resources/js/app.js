// Renderer, event bus and BFF helpers come from the mc-semantic-ui JARs (served at /sui/*),
// so a framework fix lands in every app by a version bump.
import { SuiRenderer, installDefaultHandlers } from "/sui/renderer.js";
import { SuiEventBus }                         from "/sui/eventbus.js";
import { bffFetch }                            from "/sui/bff.js";
// Every extension on the classpath declares its assets in META-INF/sui/assets.json;
// the server resolves them into this one module.
import { installAll }                   from "/sui/assets.js";
import { installMarkdownSafety }       from "/js/markdown-safety.js";
import { watchConnectionBudget }        from "/js/connection-budget.js";
import { installAudioRecorder }         from "/js/audio-recorder.js";
import { installVoiceConversation }     from "/js/voice-conversation.js";
import { installImagePaste }            from "/js/image-paste.js";
import { installCopyField }             from "/js/copy-field.js";
import { installSpeechTest }            from "/js/speech-test.js";

const main = document.getElementById("main");

const renderer = installDefaultHandlers(new SuiRenderer(main));

// The shell is server-rendered (AdminLayout) inside #main, so the bus handles its links.
// UI paths are API paths: every admin section answers JSON on the URL the browser shows.

/**
 * The /login page signs in only on a click, never by redirect, so a failing
 * OAuth flow cannot loop.
 */
function handle401() {
    window.location.href = "/login";
    return true;
}

// Lost-stream notice (see noticeLostStream). Declared before the bus: it calls
// its state listener at once.
const reportedStreams = new WeakSet();      // handles already told about, one notice per loss
let attachedStreams = new Map();            // channel → handle at the last notification
let latestStreams = [];
const lostChannels = new Set();             // what the "interrupted" badge is about

const STREAM_INTERRUPTED = "⚠ Connection lost";
const SERVER_LOST = "⚠ Server unreachable — reconnecting…";

const bus = new SuiEventBus(renderer, main);
bus.setFetcher(bffFetch)
   .setOnUnauthenticated(handle401)
   // App-defined SSE event: chat errors come over the same stream as patches.
   .onStreamEvent("error", (msg) => showStreamError(msg))
   // The user's own feed, on every page: re-raised as a DOM event for whoever
   // owns the elements it concerns (chat-ui.js).
   .onStreamEvent("user", (data) => {
       let event;
       try { event = JSON.parse(data); } catch { return; }
       document.dispatchEvent(new CustomEvent("mc-user-event", { detail: event }));
   })
   .onStreamStateChange(noticeLostStream);

// Before anything renders, and after the bus exists: an extension may fire
// triggers through it. One that fails is logged and skipped.
await installAll(renderer, bus);
// After the markdown extension has loaded marked, before anything renders: raw
// HTML in markdown is shown as text (see markdown-safety.js).
await installMarkdownSafety();

// Too many tabs: each holds a stream or two, and a browser allows six per
// site. The tabs count each other and warn before the seventh stalls them all.
watchConnectionBudget(bus);

installAudioRecorder(bus);

// The chat composer's hands-free voice conversation; the chat page draws its turns.
installVoiceConversation(bus);

// An image pasted into the chat composer is attached to the chat.
installImagePaste(bus, bffFetch);

installCopyField(bus);

// The Speak button of a text-to-speech config's test dialog.
installSpeechTest(bus);

// Console hook: the bus lives in this module's scope, so without this nothing
// of it is reachable from DevTools.
let heldStreams = [];
bus.onStreamStateChange((list) => { heldStreams = list; });
window.mc = {
    bus,
    streams: () => heldStreams.map((h) => ({
        channel: h.channelId, state: h.state, attached: h.pageAttached, buffered: h.bufferedEvents.length,
    })),
};

/**
 * A page's stream never ends on its own while what it feeds is on the page
 * (see finishedOnPurpose for the one that does), so one that
 * is lost — the bus marks it "errored" (it ended, or went silent past the
 * heartbeat), or "completed" with its page attached — leaves the page deaf:
 * new messages would not show and the composer could stay on Stop for good.
 * A badge above the composer tells the user and offers Reconnect (see
 * reconnect); nothing reconnects by itself, except after the server itself
 * was down (see connectionLost).
 */
function noticeLostStream(streams) {
    latestStreams = streams;
    const lost = [];
    for (const s of streams) {
        if (s.pageAttached && (s.state === "completed" || s.state === "errored") && !reportedStreams.has(s)) {
            reportedStreams.add(s);
            if (!finishedOnPurpose(s)) lost.push(s.channelId);
        }
    }
    // A stream that vanished from the list: the page closed it on purpose
    // (navigation, or a successor took its channel), or it was lost. Only one
    // whose target is still on screen once the new page has landed — a view
    // transition swaps the DOM a frame late — and that has no successor is lost.
    const vanished = [...attachedStreams].filter(([channel, handle]) =>
        !streams.some(s => s.channelId === channel) && !reportedStreams.has(handle));
    attachedStreams = new Map(streams.filter(s => s.pageAttached).map(s => [s.channelId, s]));
    if (lost.length) reportLostStreams(lost);
    if (vanished.length) setTimeout(() => {
        const deaf = vanished.filter(([channel]) => !hasLiveStream(channel) && streamTargetShown(channel));
        deaf.forEach(([, handle]) => reportedStreams.add(handle));
        if (deaf.length) reportLostStreams(deaf.map(([channel]) => channel));
    }, 1000);
    scheduleBannerCheck();
}

/** Asks the server first: a dead server gets its own notice with automatic recovery. */
function reportLostStreams(channels) {
    channels.forEach(c => lostChannels.add(c));
    if (noticeLostStream._probing) return;
    noticeLostStream._probing = true;
    probeServer()
        .then(alive => {
            if (!alive) connectionLost();
            else if (!connectionLost._polling) showLostStreamBadge(STREAM_INTERRUPTED, "interrupted");
        })
        .finally(() => { noticeLostStream._probing = false; });
}

/**
 * A stream of finite work — a workflow's live run — ends itself: its last event
 * replaces the element its events landed in with the outcome, then the server
 * closes it. Nothing on the page listens any more, so nothing is lost.
 */
function finishedOnPurpose(stream) {
    return stream.state === "completed" && !streamTargetShown(stream.channelId);
}

function hasLiveStream(channel) {
    return latestStreams.some(s => s.channelId === channel && (s.state === "idle" || s.state === "running"));
}

/** The element a stream's events land in, by the event bus's convention. */
function streamTargetShown(channel) {
    return document.querySelector(`[data-sui-stream-target="${CSS.escape(channel)}"]`) != null
        || document.getElementById(channel) != null;
}

/**
 * The "interrupted" badge goes once the page it was about is gone or has its
 * streams again — the user navigated away, or a new page reopened them.
 */
function scheduleBannerCheck() {
    clearTimeout(scheduleBannerCheck._t);
    scheduleBannerCheck._t = setTimeout(() => {
        if (document.getElementById("stream-lost-banner")?.dataset.kind === "interrupted") removeBadgeIfHealed();
    }, 1000);
}

/** Removes the badge when every lost stream is live again or off screen; true if it is gone. */
function removeBadgeIfHealed() {
    if (![...lostChannels].every(c => hasLiveStream(c) || !streamTargetShown(c))) return false;
    document.getElementById("stream-lost-banner")?.remove();
    lostChannels.clear();
    return true;
}

/** True when the server answers at all — any HTTP status below 500 is a live server. */
function probeServer() {
    return fetch("/chat/streams", { headers: { Accept: "application/json" }, cache: "no-store" })
        .then(res => res.status < 500)
        .catch(() => false);
}

/**
 * Shows the badge, polls with backoff until the server answers, then
 * reconnects once, so the tab heals without a click. Once per recovery, not
 * per stream end, so a flapping connection cannot loop.
 */
function connectionLost() {
    if (connectionLost._polling) return;
    connectionLost._polling = true;
    showLostStreamBadge(SERVER_LOST, "server");
    let delay = 2000;
    const tick = () => probeServer().then(alive => {
        if (alive) {
            connectionLost._polling = false;
            void reconnect();
            return;
        }
        delay = Math.min(delay * 2, 30000);
        setTimeout(tick, delay);
    });
    setTimeout(tick, delay);
}

/**
 * Re-fetches the current page through the bus, without a browser reload: the
 * chat is re-rendered from the server and the bus reopens the streams the page
 * lists; the badge goes once they are live again, otherwise Reconnect is offered
 * anew. The address bar already shows this URL, so no history entry is pushed;
 * the swap runs without a view transition, so the new composer is in place when
 * navigate returns and gets back the draft the user had not sent yet.
 */
async function reconnect() {
    const draft = composerField()?.value ?? "";
    const transitions = renderer.viewTransitions;
    renderer.viewTransitions = false;
    bus.setHistoryEnabled(false);
    try {
        await bus.navigate(window.location.pathname + window.location.search);
    } finally {
        bus.setHistoryEnabled(true);
        renderer.viewTransitions = transitions;
    }
    const field = composerField();
    if (draft && field && !field.value) {
        field.value = draft;
        field.dispatchEvent(new Event("input", { bubbles: true }));   // Send and the height follow the text
    }
    // The bus registers a reopened stream before its request goes out, so a
    // page that came back has its streams live by now.
    if (!removeBadgeIfHealed()) {
        const button = document.querySelector("#stream-lost-banner button");
        if (button) button.disabled = false;
    }
}

/** The chat composer (ChatFormComponent), if the page has one. */
function composer() {
    return document.querySelector("form.chat-form");
}

function composerField() {
    return composer()?.querySelector('textarea[name="message"]') ?? null;
}

/**
 * A small badge directly above the chat composer; on a page without one, in the
 * top-right corner.
 */
function showLostStreamBadge(message, kind) {
    const shown = document.getElementById("stream-lost-banner");
    if (shown) {
        shown.dataset.kind = kind;
        shown.querySelector("span").textContent = message;
        return;
    }

    const badge = document.createElement("div");
    badge.id = "stream-lost-banner";
    badge.setAttribute("role", "alert");
    badge.dataset.kind = kind;
    badge.style.cssText = "display:flex;align-items:center;gap:8px;width:fit-content;"
        + "padding:4px 6px 4px 10px;background:#fef3c7;color:#92400e;border:1px solid #fcd34d;"
        + "border-radius:999px;font-size:12px;line-height:1.4;";

    const text = document.createElement("span");
    text.textContent = message;
    badge.appendChild(text);

    const button = document.createElement("button");
    button.type = "button";
    button.textContent = "Reconnect";
    button.style.cssText = "font:inherit;font-weight:600;padding:1px 8px;border-radius:999px;"
        + "border:1px solid #d97706;background:#fff;color:#92400e;cursor:pointer;";
    button.addEventListener("click", () => { button.disabled = true; void reconnect(); });
    badge.appendChild(button);

    const close = document.createElement("button");
    close.type = "button";
    close.setAttribute("aria-label", "Dismiss");
    close.textContent = "×";
    close.style.cssText = "font:inherit;font-size:14px;line-height:1;padding:0 4px;border:none;"
        + "background:none;color:inherit;cursor:pointer;";
    close.addEventListener("click", () => badge.remove());
    badge.appendChild(close);

    const form = composer();
    if (form) {
        badge.style.margin = "0 auto 6px";
        form.before(badge);
    } else {
        badge.style.cssText += "position:fixed;top:16px;right:16px;z-index:9999;"
            + "box-shadow:0 4px 12px rgba(0,0,0,.1);";
        document.body.appendChild(badge);
    }
}

function showStreamError(message) {
    let banner = document.getElementById("stream-error-banner");
    if (!banner) {
        banner = document.createElement("div");
        banner.id = "stream-error-banner";
        banner.className = "sui-error";
        banner.style.cssText = "position:fixed;top:16px;right:16px;max-width:480px;z-index:9999;padding:10px 14px;background:#fee2e2;color:#991b1b;border:1px solid #fca5a5;border-radius:6px;box-shadow:0 4px 12px rgba(0,0,0,.1);font-size:13px;line-height:1.4;";
        document.body.appendChild(banner);
    }
    banner.textContent = "⚠ " + message;
    clearTimeout(showStreamError._t);
    showStreamError._t = setTimeout(() => banner.remove(), 10000);
}

// Embedded workflow admin: a click on a diagram node opens its step dialog.

main.addEventListener("sui-diagram-node-selected", async (event) => {
    const stepRef = event.detail && event.detail.stepRef;
    if (!stepRef) return;                        // synthetic nodes (start/end/branch)
    const wf = workflowFromUrl();
    if (!wf) return;
    const res = await fetch(`/workflow-admin/${wf}/step/${encodeURIComponent(stepRef)}`,
                            { headers: { Accept: "application/json" } });
    if (res.ok) bus.applyPatch(await res.json());
});

/** The workflow name is the second path segment: /workflow-admin/{wf}[/...]. */
function workflowFromUrl() {
    const segments = window.location.pathname.split("/").filter(Boolean);
    return segments[0] === "workflow-admin" ? segments[1] : null;
}

/*
 * The menu's active row follows the address. The server marks it when it draws
 * a page; an entry of the menu that is replaced live (the chats) is drawn for
 * no page in particular, so the mark is put back here, by the server's rule:
 * a row is active when the address starts with its link. Where no row matches,
 * the server's marks stand.
 */
const MENU_ID = "app-menu";

function leadsTo(href, path) {
    if (!href || href === "#") return false;
    if (href === "/admin/agents" && path.startsWith("/admin/sessions")) return true;
    return path.startsWith(href);
}

function markActiveMenuRow() {
    const menu = document.getElementById(MENU_ID);
    if (!menu) return;
    const path = window.location.pathname;
    const links = Array.from(menu.querySelectorAll("li.sui-menu-item > a.sui-menu-link[data-href]"));
    if (!links.some((link) => leadsTo(link.dataset.href, path))) return;
    for (const link of links) {
        const active = leadsTo(link.dataset.href, path);
        if (link.parentNode.classList.contains("is-active") !== active) {
            link.parentNode.classList.toggle("is-active", active);
        }
        if (active && link.getAttribute("aria-current") !== "page") link.setAttribute("aria-current", "page");
        if (!active && link.hasAttribute("aria-current")) link.removeAttribute("aria-current");
    }
}

let menuMarkScheduled = false;
function scheduleMenuMark() {
    if (menuMarkScheduled) return;
    menuMarkScheduled = true;
    // After the address has followed the page: the bus pushes it once the page is drawn.
    setTimeout(() => {
        menuMarkScheduled = false;
        markActiveMenuRow();
    }, 0);
}

new MutationObserver((mutations) => {
    if (mutations.some((m) => m.target instanceof Element && m.target.closest("#" + MENU_ID))) scheduleMenuMark();
}).observe(document.documentElement, {
    childList: true,
    subtree: true,
    // A patch morphs a row in place: the mark goes with its class, and no node is added.
    attributes: true,
    attributeFilter: ["class"],
});
window.addEventListener("popstate", scheduleMenuMark);

// Keep the query string: a reload or deep link must land on that page, not the defaults.

bus.start(window.location.pathname === "/"
    ? "/admin/agents"
    : window.location.pathname + window.location.search);
