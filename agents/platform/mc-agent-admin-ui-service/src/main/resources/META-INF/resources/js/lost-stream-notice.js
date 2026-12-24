/**
 * Lost-stream notice: tells the user when a stream the page listens to is gone, and brings the page back.
 * Installed once per document, before any page is rendered.
 */
export function installLostStreamNotice(renderer, bus) {
    const reportedStreams = new WeakSet();      // handles already told about, one notice per loss
    let attachedStreams = new Map();            // channel → handle at the last notification
    let latestStreams = [];
    const lostChannels = new Set();             // what the "interrupted" badge is about

    const STREAM_INTERRUPTED = "⚠ Connection lost";
    const SERVER_LOST = "⚠ Server unreachable — reconnecting…";

    bus.onStreamStateChange(noticeLostStream);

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
}
