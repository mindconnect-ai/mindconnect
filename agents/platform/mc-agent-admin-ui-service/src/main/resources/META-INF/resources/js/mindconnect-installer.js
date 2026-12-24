// What mindconnect's screens need of the renderer, whichever document shows them: the admin application's
// (app.js) or a host's that frames them itself. The document owns the renderer, the bus and the start.
import { bffFetch }                    from "/sui/bff.js";
import { installMarkdownSafety }       from "/js/markdown-safety.js";
import { watchConnectionBudget }       from "/js/connection-budget.js";
import { installAudioRecorder }        from "/js/audio-recorder.js";
import { installVoiceConversation }    from "/js/voice-conversation.js";
import { installImagePaste }           from "/js/image-paste.js";
import { installCopyField }            from "/js/copy-field.js";
import { installSpeechTest }           from "/js/speech-test.js";
import { installLostStreamNotice }     from "/js/lost-stream-notice.js";

/**
 * Runs after the extensions on the classpath are installed (the markdown one has loaded marked by then) and
 * before anything renders. `main` is the element the pages are rendered into.
 */
export async function install(renderer, bus, main) {
    // App-defined SSE event: chat errors come over the same stream as patches.
    bus.onStreamEvent("error", (msg) => showStreamError(msg))
       // The user's own feed, on every page: re-raised as a DOM event for whoever
       // owns the elements it concerns (chat-ui.js).
       .onStreamEvent("user", (data) => {
           let event;
           try { event = JSON.parse(data); } catch { return; }
           document.dispatchEvent(new CustomEvent("mc-user-event", { detail: event }));
       });
    installLostStreamNotice(renderer, bus);

    // Raw HTML in markdown is shown as text (see markdown-safety.js).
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
}

/** The workflow name is the second path segment: /workflow-admin/{wf}[/...]. */
function workflowFromUrl() {
    const segments = window.location.pathname.split("/").filter(Boolean);
    return segments[0] === "workflow-admin" ? segments[1] : null;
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
