/**
 * A spoken back-and-forth with the agent of the open chat, hands-free.
 *
 * The first click opens the microphone and the voice WebSocket for the chat's
 * session; from then on every utterance goes to the agent as a turn of that
 * session, and its answer is played sentence by sentence. Talking while the
 * agent speaks hushes its voice, not its turn: what the user says goes into the
 * running turn, as a message typed into it would. The second click ends the
 * conversation.
 *
 * This script draws no text: a turn of the session is drawn on the chat page
 * by the session's stream like a typed one. It only listens, plays and says
 * where the conversation stands, in the composer's placeholder and on the
 * button.
 *
 * The microphone is held until the conversation ends, so every way out —
 * second click, another chat, leaving the page, the socket closing — goes
 * through stop(), which releases it.
 */
import { pickFormat } from "/js/audio-recorder.js";

/** Every number that decides how the conversation feels; levels are the RMS of the signal, 0…1. */
export const TUNING = {
    tickMs: 50,
    // Louder than this is the user speaking, at least; a quiet room's own level raises it (floorFactor).
    threshold: 0.015,
    // While the agent speaks: what echo cancellation leaves of its voice, and noise around, must not
    // count as the user talking over it.
    playbackThreshold: 0.08,
    floorFactor: 3,
    // Voiced this long before an utterance starts; while the agent speaks, this long before it is
    // interrupted — longer, so a cough or a door does not silence it.
    onsetMs: 150,
    bargeInMs: 600,
    // Quiet this long ends an utterance; less voiced time than minSpeechMs in it was noise.
    silenceMs: 900,
    minSpeechMs: 400,
    // While the agent waits for a spoken answer, a short "Ja" is one too: whatever started is sent.
    answerMinSpeechMs: 150,
    maxUtteranceMs: 60000,
    // A recorder that has heard only silence this long starts afresh, so a long pause sends no long file.
    rearmMs: 10000,
};

/** What the user is doing, from one microphone level per tick: "start", "end", "noise" or null. */
export function createUtteranceDetector(t = TUNING) {
    let phase = "quiet";
    let since = 0;
    let lastVoice = 0;
    let voiced = 0;
    let last = 0;
    let floor = 0;
    return {
        get speaking() { return phase === "speaking"; },
        get voicedMs() { return voiced; },
        reset() { phase = "quiet"; last = 0; },
        /**
         * @param playing     whether the agent's voice is coming out of the speakers
         * @param shortAnswer whether the agent waits for a spoken answer, which may be one short word
         */
        step(level, now, playing, shortAnswer = false) {
            const dt = last ? Math.min(now - last, 250) : 0;
            last = now;
            const threshold = Math.max(playing ? t.playbackThreshold : t.threshold, floor * t.floorFactor);
            const loud = level >= threshold;
            if (phase === "quiet") {
                if (!playing) floor = floor ? floor * 0.95 + level * 0.05 : level;
                if (loud) { phase = "onset"; since = now; }
                return null;
            }
            if (phase === "onset") {
                if (!loud) { phase = "quiet"; return null; }
                if (now - since < (playing ? t.bargeInMs : t.onsetMs)) return null;
                phase = "speaking";
                lastVoice = now;
                voiced = now - since;
                return "start";
            }
            if (loud) { lastVoice = now; voiced += dt; }
            if (now - lastVoice < t.silenceMs && now - since < t.maxUtteranceMs) return null;
            phase = "quiet";
            return voiced >= (shortAnswer ? t.answerMinSpeechMs : t.minSpeechMs) ? "end" : "noise";
        },
    };
}

/**
 * The agent's sentences, played one after the other. {@code play(item)} starts one and returns
 * {done, stop(reason), pause, resume}; {@code onIdle} runs when the last one has been played out,
 * {@code onDropped(item, reason)} for each one a clear drops before it was played.
 */
export function createPlaybackQueue(play, onIdle = () => {}, onDropped = () => {}) {
    const waiting = [];
    let current = null;
    let held = false;
    function next() {
        if (current || held) return;
        if (!waiting.length) { onIdle(); return; }
        const mine = play(waiting.shift());
        current = mine;
        mine.done.finally(() => {
            if (current !== mine) return;
            current = null;
            next();
        });
    }
    return {
        get busy() { return current !== null || waiting.length > 0; },
        push(item) { waiting.push(item); next(); },
        /** Holds the agent back while the user may be speaking; resume() lets it go on. */
        hold() { held = true; if (current) current.pause(); },
        resume() { held = false; if (current) current.resume(); else next(); },
        clear(reason) {
            waiting.splice(0).forEach(item => onDropped(item, reason));
            held = false;
            const playing = current;
            current = null;
            if (playing) playing.stop(reason);
        },
    };
}

/** Where the conversation stands, as the user is told it. */
export function phaseOf(s) {
    if (!s.connected) return "connecting";
    if (s.waiting && !s.playing) return "waiting";
    if (s.userSpeaking) return "hearing";
    if (s.playing) return "speaking";
    if (s.transcribing) return "transcribing";
    if (s.turnOpen) return s.queued ? "queued" : "thinking";
    return "listening";
}

const STATUS = {
    connecting: "Voice: connecting…",
    listening: "Listening — just speak",
    hearing: "Listening…",
    transcribing: "Transcribing…",
    thinking: "Thinking…",
    queued: "Waiting for the running turn to end…",
    speaking: "Speaking — talk to interrupt",
    waiting: "Waiting for your answer in the chat…",
};

const ASKING = ["needs_approval", "needs_input"];
/** Errors after which what was said will not be transcribed any more. */
const UNHEARD = ["nothing_heard", "utterance_too_long", "turn_failed"];

/** Lets a context made within a tap play from then on, also where sound needs a gesture (iOS). */
function unlock(context) {
    const silence = context.createBufferSource();
    silence.buffer = context.createBuffer(1, 1, context.sampleRate);
    silence.connect(context.destination);
    silence.start();
}

/** Resolves once {@code context} runs; a context the browser holds (it wants a gesture) fails with its state. */
function running(context) {
    if (context.state === "running") return Promise.resolve();
    return Promise.race([context.resume(), new Promise(resolve => setTimeout(resolve, 1000))]).then(() => {
        if (context.state !== "running") throw Object.assign(new Error(context.state), { name: "audio_context_" + context.state });
    });
}

/**
 * Plays one sentence through the conversation's audio context, which the tap that opened it unlocked;
 * {@code report(event, reason)} hears that it started, and how it ended.
 */
function playDecoded(context, item, report) {
    let finish;
    let over = false;
    let started = false;
    let paused = false;
    let buffer = null;
    let source = null;
    let startedAt = 0;
    let offset = 0;
    const done = new Promise(resolve => { finish = resolve; });
    const end = (event, reason) => {
        if (over) return;
        over = true;
        report(event, reason);
        finish();
    };
    const halt = () => {
        const playing = source;
        source = null;
        if (!playing) return;
        playing.onended = null;
        try { playing.stop(); } catch { /* not started */ }
    };
    const playFrom = from => {
        const mine = context.createBufferSource();
        mine.buffer = buffer;
        mine.connect(context.destination);
        mine.onended = () => { if (source === mine) end("playback_ended"); };
        source = mine;
        startedAt = context.currentTime - from;
        mine.start(0, from);
        if (!started) {
            started = true;
            report("playback_started");
        }
    };
    item.blob.arrayBuffer()
        .then(bytes => context.decodeAudioData(bytes))
        .then(decoded => { buffer = decoded; return running(context); })
        .then(() => { if (!over && !paused) playFrom(0); })
        .catch(e => end("playback_failed", (e && e.name) || "decode_failed"));
    return {
        done,
        stop(reason) { halt(); end("playback_dropped", reason || "stopped"); },
        pause() {
            if (paused) return;
            paused = true;
            if (source) offset = context.currentTime - startedAt;
            halt();
        },
        resume() {
            if (!paused) return;
            paused = false;
            if (buffer && !over) playFrom(offset);
        },
    };
}

function rms(analyser, buffer) {
    analyser.getFloatTimeDomainData(buffer);
    let sum = 0;
    for (let i = 0; i < buffer.length; i++) sum += buffer[i] * buffer[i];
    return Math.sqrt(sum / buffer.length);
}

/** One MediaRecorder run; every utterance gets its own, because only a run's first piece carries the header. */
function record(stream, format, onError) {
    const recorder = new MediaRecorder(stream, { mimeType: format.mime });
    const chunks = [];
    recorder.addEventListener("error", e => onError((e.error && e.error.name) || "recorder_error"));
    recorder.addEventListener("dataavailable", e => { if (e.data && e.data.size > 0) chunks.push(e.data); });
    const stopped = new Promise(resolve => recorder.addEventListener("stop", resolve));
    recorder.start();
    return {
        startedAt: performance.now(),
        /** The recording so far, as one file; ends the run. */
        async finish() {
            if (recorder.state !== "inactive") recorder.stop();
            await stopped;
            return new Blob(chunks, { type: format.mime });
        },
        discard() { if (recorder.state !== "inactive") recorder.stop(); },
    };
}

export function installVoiceConversation(bus) {
    let conv = null;

    function toast(message, level = "ERROR") {
        bus.applyPatch({ toasts: [{ level, title: "Voice conversation", message }] });
    }

    /** Tells the server what happened here that it cannot see, for its log; it changes nothing there. */
    function report(c, event, sequence, reason) {
        if (conv !== c || c.ws.readyState !== WebSocket.OPEN) return;
        c.ws.send(JSON.stringify({ type: "client_event", event, sequence, reason }));
    }

    function playbackReported(c, item, event, reason) {
        report(c, event, item.sequence, reason);
        if (event !== "playback_failed" || c.toldPlaybackBlocked) return;
        if (reason === "NotAllowedError" || String(reason).startsWith("audio_context_")) {
            c.toldPlaybackBlocked = true;
            toast("The browser paused the agent's voice. Tap the page to hear it again.", "WARN");
            const again = () => c.audio.resume().catch(() => {});
            document.addEventListener("click", again, { once: true });
            document.addEventListener("touchend", again, { once: true });
        }
    }

    function elements(c) {
        const form = document.getElementById(c.formId);
        return {
            form,
            button: form && form.querySelector('[data-action="voice"]'),
            area: form && form.querySelector("textarea"),
        };
    }

    /** Button and placeholder say where the conversation stands; run again after every patch of the composer. */
    function show(c) {
        const { button, area } = elements(c);
        const phase = phaseOf({ ...c.state, playing: c.queue.busy, userSpeaking: c.detector.speaking });
        if (button) {
            button.classList.add("is-conversing");
            button.dataset.voiceState = phase;
            button.setAttribute("aria-pressed", "true");
            button.setAttribute("aria-label", "End voice conversation");
            button.setAttribute("title", "End voice conversation");
        }
        if (area) {
            if (c.placeholder === undefined) c.placeholder = area.placeholder;
            area.placeholder = c.note || STATUS[phase];
        }
    }

    function stop(reason, why) {
        const c = conv;
        if (!c) return;
        conv = null;
        clearInterval(c.timer);
        clearTimeout(c.noteTimer);
        c.observer.disconnect();
        window.removeEventListener("pagehide", c.onPageHide);
        document.removeEventListener("visibilitychange", c.onVisibility);
        document.removeEventListener("mc-user-event", c.onUserEvent);
        c.queue.clear("conversation_ended");
        if (c.recording) c.recording.discard();
        c.stream.getTracks().forEach(track => track.stop());
        c.audio.close().catch(() => {});
        if (c.ws.readyState === WebSocket.OPEN) c.ws.send(JSON.stringify({ type: "bye", why: why || "ended" }));
        if (c.ws.readyState <= WebSocket.OPEN) c.ws.close();
        const { button, area } = elements(c);
        if (button) {
            button.classList.remove("is-conversing");
            delete button.dataset.voiceState;
            button.removeAttribute("aria-pressed");
            button.setAttribute("aria-label", "Voice conversation");
            button.setAttribute("title", "Voice conversation");
        }
        if (area && c.placeholder !== undefined) area.placeholder = c.placeholder;
        if (reason) toast(reason);
    }

    /** A short remark in place of the status, e.g. that nothing was heard. */
    function note(c, text) {
        c.note = text;
        clearTimeout(c.noteTimer);
        c.noteTimer = setTimeout(() => { c.note = null; show(c); }, 2500);
        show(c);
    }

    function arm(c) {
        if (!c.recording) c.recording = record(c.stream, c.format, reason => report(c, "microphone_stopped", undefined, reason));
    }

    function disarm(c) {
        if (c.recording) c.recording.discard();
        c.recording = null;
    }

    async function sendUtterance(c) {
        const recording = c.recording;
        c.recording = null;
        arm(c);
        const blob = await recording.finish();
        if (conv !== c) return;
        if (blob.size === 0) {
            Object.assign(c.state, { accepting: true, transcribing: false, turnOpen: c.turnWasOpen });
            note(c, "Nothing heard — try again");
            return;
        }
        c.ws.send(blob);
        c.ws.send(JSON.stringify({ type: "audio_end" }));
    }

    function tick(c) {
        if (!c.state.connected || c.state.waiting) return;
        const now = performance.now();
        const playing = c.queue.busy;
        const heard = c.detector.step(rms(c.analyser, c.samples), now, playing, c.state.answering);
        if (heard === "start") {
            if (playing) {
                // Barge-in: the agent's voice stops at once; its turn goes on and hears what the user says.
                c.queue.clear("hushed");
                c.ws.send(JSON.stringify({ type: "hush" }));
                c.hushed = true;
                c.state.accepting = false;
                arm(c);
            } else {
                c.queue.hold();
            }
        } else if (heard === "end") {
            // The answer that was coming belongs to what the user said before.
            c.queue.clear("superseded");
            c.state.accepting = false;
            c.turnWasOpen = c.state.turnOpen;
            c.state.turnOpen = true;
            c.state.transcribing = true;
            c.state.queued = false;
            c.hushed = false;
            sendUtterance(c);
        } else if (heard === "noise") {
            report(c, "utterance_dropped", undefined, "too_short_" + Math.round(c.detector.voicedMs) + "ms");
            // A barge-in that was only noise: the agent speaks on from what it writes next.
            if (c.hushed) {
                c.ws.send(JSON.stringify({ type: "resume" }));
                c.hushed = false;
                c.state.accepting = true;
            }
            disarm(c);
            arm(c);
            c.queue.resume();
        } else if (!c.detector.speaking && !playing && c.recording && now - c.recording.startedAt > TUNING.rearmMs) {
            disarm(c);
            arm(c);
        }
        if (playing && !c.detector.speaking && c.recording) disarm(c);
        if (!playing && !c.recording) arm(c);
        show(c);
    }

    function onEvent(c, event) {
        switch (event.type) {
            case "ready":
                c.state.connected = true;
                if (!event.speech) note(c, "Answers come as text only on this server");
                break;
            case "transcript":
                c.state.accepting = true;
                c.state.transcribing = false;
                break;
            case "queued":
                c.state.queued = true;
                break;
            case "steered":
                // What the user said went into the running turn: no new turn, its answer goes on.
                c.state.turnOpen = true;
                c.state.accepting = true;
                break;
            case "speech":
                c.expectAudio = c.state.accepting ? (event.contentType || "audio/mpeg") : null;
                c.expectSequence = event.sequence ?? event.seq;
                break;
            case "incomplete":
                // The agent asks. Asked aloud, the next utterance is the answer: listen on. Otherwise the
                // user answers the card in the chat, so nothing is heard meanwhile.
                if (event.answerByVoice) {
                    c.state.accepting = true;
                    c.state.answering = true;
                    break;
                }
                c.state.waiting = true;
                c.detector.reset();
                disarm(c);
                break;
            case "done":
                // The turn came to its end, also when its question was answered in the chat.
                c.state.answering = false;
                break;
            case "answered":
                // What the user said answered the question: the turn goes on and is spoken.
                c.state.answering = false;
                c.state.turnOpen = true;
                c.state.accepting = true;
                break;
            case "turn_done":
                c.state.turnOpen = false;
                c.state.transcribing = false;
                c.state.queued = false;
                break;
            case "error":
                if (!c.state.connected) { stop(event.message || "The conversation could not start."); return; }
                if (UNHEARD.includes(event.code)) Object.assign(c.state, { transcribing: false, accepting: true });
                if (event.code === "nothing_heard") {
                    // A turn still running goes on and is heard again; an idle one gets turn_done next.
                    c.state.accepting = true;
                    c.state.turnOpen = c.turnWasOpen;
                    note(c, "Nothing heard — try again");
                } else {
                    toast(event.message || event.code, event.code === "speech_failed" ? "WARN" : "ERROR");
                }
                break;
            default:
                break; // token: the chat page draws the turn from the session's stream
        }
        show(c);
    }

    async function start(ctx) {
        const formId = ctx.trigger && ctx.trigger.payload;
        const url = new URL(ctx.url, window.location.href);
        const sessionId = url.searchParams.get("sessionId");
        url.protocol = url.protocol === "https:" ? "wss:" : "ws:";
        if (!window.isSecureContext || !navigator.mediaDevices) {
            toast("The microphone needs HTTPS — this page is served over plain HTTP.");
            return;
        }
        const format = pickFormat();
        if (!format || typeof AudioContext === "undefined") {
            toast("This browser cannot record audio.");
            return;
        }
        // Made in the tap that opens the conversation, before anything is awaited: the agent's voice plays
        // through it, and on iOS only a context started by a gesture may play without another one.
        const audio = new AudioContext();
        audio.resume().catch(() => {});
        unlock(audio);
        let stream;
        try {
            stream = await navigator.mediaDevices.getUserMedia(
                { audio: { echoCancellation: true, noiseSuppression: true } });
        } catch (e) {
            audio.close().catch(() => {});
            toast(e && e.name === "NotAllowedError" ? "The browser blocked the microphone." : "No microphone available.");
            return;
        }
        if (conv) { stream.getTracks().forEach(track => track.stop()); audio.close().catch(() => {}); return; } // a second click won the race
        const analyser = audio.createAnalyser();
        analyser.fftSize = 1024;
        audio.createMediaStreamSource(stream).connect(analyser);

        const ws = new WebSocket(url.href);
        ws.binaryType = "arraybuffer";
        const c = {
            formId, sessionId, format, stream, audio, analyser, ws,
            samples: new Float32Array(analyser.fftSize),
            detector: createUtteranceDetector(),
            state: { connected: false, waiting: false, turnOpen: false, transcribing: false, queued: false, accepting: true,
                answering: false },
            recording: null,
            hushed: false,
            turnWasOpen: false,
            expectAudio: null,
            note: null,
        };
        c.queue = createPlaybackQueue(
            item => playDecoded(audio, item, (event, reason) => playbackReported(c, item, event, reason)),
            () => { if (conv === c) show(c); },
            (item, reason) => report(c, "playback_dropped", item.sequence, reason));
        conv = c;
        stream.getAudioTracks().forEach(track => {
            track.addEventListener("ended", () => report(c, "microphone_stopped", undefined, "track_ended"));
            track.addEventListener("mute", () => report(c, "microphone_stopped", undefined, "track_muted"));
            track.addEventListener("unmute", () => report(c, "microphone_resumed", undefined, "track_unmuted"));
        });
        audio.addEventListener("statechange", () => report(c,
            audio.state === "running" ? "microphone_resumed" : "microphone_stopped", undefined,
            "audio_context_" + audio.state));

        ws.addEventListener("open", () => ws.send(JSON.stringify(
            { type: "start", sessionId, inputFormat: format.ext })));
        ws.addEventListener("message", (e) => {
            if (conv !== c) return;
            if (typeof e.data !== "string") {
                // The audio of the sentence the last speech frame announced.
                if (c.expectAudio) {
                    c.queue.push({ blob: new Blob([e.data], { type: c.expectAudio }), sequence: c.expectSequence });
                } else {
                    report(c, "playback_dropped", c.expectSequence,
                        c.expectSequence === undefined ? "unannounced" : "not_accepting");
                }
                c.expectAudio = null;
                c.expectSequence = undefined;
                show(c);
                return;
            }
            let event;
            try { event = JSON.parse(e.data); } catch { return; }
            onEvent(c, event);
        });
        ws.addEventListener("close", () => {
            if (conv === c) stop(c.state.connected
                ? "The voice conversation was disconnected."
                : "The voice conversation could not be opened.");
        });

        // The user answered what the agent asked (in the chat): the turn goes on or is over, listen again.
        c.onUserEvent = (e) => {
            const event = e.detail;
            if (!c.state.waiting || !event || event.type !== "session_status" || event.sessionId !== sessionId) return;
            if (ASKING.includes(event.status)) return;
            c.state.waiting = false;
            show(c);
        };
        document.addEventListener("mc-user-event", c.onUserEvent);
        c.onPageHide = () => stop(null, "page hidden");
        window.addEventListener("pagehide", c.onPageHide);
        c.onVisibility = () => {
            report(c, document.hidden ? "page_hidden" : "page_visible");
            if (!document.hidden && audio.state !== "running") audio.resume().catch(() => {});
        };
        document.addEventListener("visibilitychange", c.onVisibility);
        // Patches replace the composer's buttons; another chat replaces the composer.
        let checking = false;
        c.observer = new MutationObserver(() => {
            if (checking) return;
            checking = true;
            requestAnimationFrame(() => {
                checking = false;
                if (conv !== c) return;
                if (document.getElementById(c.formId)) { show(c); return; }
                setTimeout(() => { if (conv === c && !document.getElementById(c.formId)) stop(null, "composer gone"); }, 300);
            });
        });
        c.observer.observe(document.body, { childList: true, subtree: true });
        c.timer = setInterval(() => tick(c), TUNING.tickMs);
        show(c);
    }

    bus.registerClientHandler("mc-voice-conversation", async (ctx) => {
        if (conv) {
            stop(null, "button");
            return null;
        }
        try {
            await start(ctx);
        } catch (e) {
            console.error("Voice conversation failed", e);
            stop("The voice conversation failed.", "start failed");
        }
        return null;
    });
}
