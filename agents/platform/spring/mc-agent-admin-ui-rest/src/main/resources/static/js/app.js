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
import { installCopyField }             from "/js/copy-field.js";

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

installCopyField(bus);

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
 * A session's stream never ends on its own while its page is mounted, so one
 * that reaches "completed" or "errored" with its page attached means the server
 * may have gone away; without a notice the composer would stay on Stop for good.
 */
function noticeLostStream(streams) {
    const suspect = streams.some(s => s.pageAttached
            && (s.state === "completed" || s.state === "errored"));
    if (!suspect || document.getElementById("stream-lost-banner") || noticeLostStream._probing) return;
    // "completed" is not proof: it also marks a turn that finished while the page
    // was away. Ask the server before claiming it is gone.
    noticeLostStream._probing = true;
    probeServer()
        .then(alive => { if (!alive) connectionLost(); })
        .finally(() => { noticeLostStream._probing = false; });
}

/** True when the server answers at all — any HTTP status below 500 is a live server. */
function probeServer() {
    return fetch("/chat/api/streams", { headers: { Accept: "application/json" }, cache: "no-store" })
        .then(res => res.status < 500)
        .catch(() => false);
}

/**
 * Shows the notice, polls with backoff until the server answers, then
 * re-requests the page once, so the tab heals without a click. Once per
 * recovery, not per stream end, so a flapping connection cannot loop.
 */
function connectionLost() {
    if (connectionLost._polling) return;
    connectionLost._polling = true;
    showLostStreamBanner();
    let delay = 2000;
    const tick = () => probeServer().then(alive => {
        if (alive) {
            connectionLost._polling = false;
            document.getElementById("stream-lost-banner")?.remove();
            void bus.navigate(window.location.pathname + window.location.search);
            return;
        }
        delay = Math.min(delay * 2, 30000);
        setTimeout(tick, delay);
    });
    setTimeout(tick, delay);
}

function showLostStreamBanner() {
    if (document.getElementById("stream-lost-banner")) return;

    const banner = document.createElement("div");
    banner.id = "stream-lost-banner";
    banner.setAttribute("role", "alert");
    banner.style.cssText = "position:fixed;top:16px;right:16px;max-width:480px;z-index:9999;"
        + "display:flex;align-items:center;gap:12px;padding:10px 14px;"
        + "background:#fef3c7;color:#92400e;border:1px solid #fcd34d;border-radius:6px;"
        + "box-shadow:0 4px 12px rgba(0,0,0,.1);font-size:13px;line-height:1.4;";

    const text = document.createElement("span");
    text.textContent = "⚠ Connection to the server was lost. What you see may be out of date.";
    banner.appendChild(text);

    const reload = document.createElement("button");
    reload.type = "button";
    reload.textContent = "Reload";
    reload.style.cssText = "font:inherit;font-weight:600;padding:4px 10px;border-radius:4px;"
        + "border:1px solid #d97706;background:#fff;color:#92400e;cursor:pointer;";
    reload.addEventListener("click", () => location.reload());
    banner.appendChild(reload);

    const close = document.createElement("button");
    close.type = "button";
    close.setAttribute("aria-label", "Dismiss");
    close.textContent = "×";
    close.style.cssText = "font:inherit;font-size:16px;line-height:1;padding:0 4px;border:none;"
        + "background:none;color:inherit;cursor:pointer;";
    close.addEventListener("click", () => banner.remove());
    banner.appendChild(close);

    document.body.appendChild(banner);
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

// Keep the query string: a reload or deep link must land on that page, not the defaults.

bus.start(window.location.pathname === "/"
    ? "/admin/agents"
    : window.location.pathname + window.location.search);
