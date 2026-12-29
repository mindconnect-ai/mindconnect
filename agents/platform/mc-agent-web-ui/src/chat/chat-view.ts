import type { BehaviorContext, SuiEventBus } from "@mindconnect-ai/mc-semantic-ui-core/eventbus";
import type { UiNode, UiPatchOperation } from "@mindconnect-ai/mc-semantic-ui-core/model";
import type { Api } from "../api/api";
import { ApiError } from "../api/http";
import type { FrameStream } from "../api/sse";
import type {
    AttachedFile, FilePart, Interruption, ManagedAgent, SessionSummary, StreamFrame, WaitingMessage, WorkingMemory,
} from "../api/types";
import {
    ATTACH_HANDLER, attachmentList, ATTACHMENTS, DETACH_HANDLER, FORM, form, QUEUE, QUEUE_HANDLER, SEND_HANDLER, STOP,
    STOP_HANDLER, tokenUsage, WAITING, waitingList, WITHDRAW_HANDLER,
} from "./composer-node";
import { ConversationReader } from "./conversation-reader";
import { childListId, DELETE_HANDLER, DOWNLOAD_HANDLER, EntryRenderer, REGENERATE_HANDLER } from "./entry-node";
import { PluginCardRegistry } from "./plugin-card";
import { ANSWER_HANDLER, answerOf, cardId, interruptionCard } from "./interruption-node";
import { type Change, type Entry, type SaidEntry, Transcript } from "./transcript";

const MESSAGES = "chat-messages";
const QUESTIONS = "chat-questions";
/** How long after it was sent a message that waits for its turn is in the session's list of them. */
const QUEUED_AFTER_MILLIS = 400;

/**
 * The conversation of one session, drawn in the browser: what the session stores as a list, kept up by the
 * session's stream while a turn runs, with the questions a turn waits on and the form that sends a message.
 */
export class ChatView {

    private readonly conversationReader: ConversationReader;
    private transcript: Transcript;
    private entryRenderer = new EntryRenderer("Assistant");
    private readonly questions = new Map<string, Interruption>();
    private session?: SessionSummary;
    private agent?: ManagedAgent | null;
    private agentName = "Assistant";
    private memory: WorkingMemory | null = null;
    private waiting: WaitingMessage[] = [];
    private attachments: AttachedFile[] = [];
    private stream?: FrameStream;
    /** Frames are taken in one after the other, also while the session is being read again. */
    private work: Promise<void> = Promise.resolve();
    private latestSequence = 0;
    private liveTurnId?: string;
    private busy = false;
    private drawn = 0;

    /** @param pluginCardRegistry the cards extensions contribute for the events of their plugins */
    constructor(private readonly api: Api, private readonly bus: SuiEventBus, private readonly sessionId: string,
                private readonly pluginCardRegistry: PluginCardRegistry) {
        this.conversationReader = new ConversationReader(api);
        this.transcript = new Transcript(pluginCardRegistry);
        const text = (ctx: BehaviorContext) => String(ctx.payload?.["message"] ?? "");
        const handlers: Record<string, (ctx: BehaviorContext) => Promise<unknown>> = {
            [SEND_HANDLER]: ctx => this.send(text(ctx), this.busy ? "steer" : "turn"),
            [QUEUE_HANDLER]: ctx => this.send(text(ctx), "turn"),
            [STOP_HANDLER]: () => this.api.cancelTurn(this.sessionId),
            [ANSWER_HANDLER]: ctx => this.answer(ctx.trigger.url ?? "", ctx.payload),
            [WITHDRAW_HANDLER]: ctx => this.api.withdrawWaitingMessage(this.sessionId, ctx.trigger.url ?? "")
                .finally(() => this.refreshWaiting()),
            [ATTACH_HANDLER]: ctx => Promise.all((ctx.files ?? []).map(file => this.api.attach(this.sessionId, file)))
                .finally(() => this.refreshAttachments()),
            [DETACH_HANDLER]: ctx => this.api.detach(this.sessionId, ctx.trigger.url ?? "")
                .finally(() => this.refreshAttachments()),
            [DELETE_HANDLER]: ctx => this.deleteFrom(Number(ctx.trigger.url)),
            [REGENERATE_HANDLER]: ctx => this.regenerate(Number(ctx.trigger.url)),
            [DOWNLOAD_HANDLER]: async ctx => this.download(ctx.trigger.url ?? ""),
        };
        // Whatever the server refuses is said to the user; nothing else is changed by it.
        for (const [name, handler] of Object.entries(handlers)) {
            bus.registerClientHandler(name, ctx => handler(ctx).then(() => undefined, error => this.refused(error)));
        }
    }

    /** The page before anything is read; {@link #open} fills it. */
    page(): UiNode {
        return {
            type: "stack", id: "chat-conversation", cssClass: "chat-conversation",
            children: [
                { type: "stack", id: "chat-feed", cssClass: "chat-feed", children: [this.messages(), this.questionList()] },
                waitingList(this.waiting), attachmentList(this.attachments), form(this.busy),
            ],
        };
    }

    open(): void {
        this.stream = this.api.sessionStream(this.sessionId, {
            frame: frame => {
                this.work = this.work.then(() => this.take(frame)).catch(error => console.error("frame not drawn", error));
            },
        });
    }

    close(): void {
        this.stream?.close();
    }

    private async take(frame: StreamFrame): Promise<void> {
        const event = frame.event;
        if (event.type === "attached") {
            this.liveTurnId = event.liveTurnId ?? undefined;
            this.latestSequence = event.latestSequence ?? 0;
            this.questions.clear();
            (event.interruptions ?? []).forEach(question => this.questions.set(question.id, question));
            await this.reload();
            this.setBusy(this.liveTurnId !== undefined);
            return;
        }
        const replayed = frame.sequence !== undefined && frame.sequence <= this.latestSequence;
        if (replayed && frame.turnId !== this.liveTurnId) return;
        switch (event.type) {
            case "interruption_requested":
                this.questions.set(event.interruption!.id, event.interruption!);
                return this.patch([{ op: "REPLACE", targetId: QUESTIONS, node: this.questionList() }]);
            case "interruption_resolved":
                this.questions.delete(event.interruptionId!);
                this.transcript.apply(event, replayed);
                return this.patch([{ op: "REMOVE", targetId: cardId(event.interruptionId!) }]);
            case "done":
            case "error":
                if (replayed) return;
                // What a plugin told of the turn is in no stored message: its cards stay until the next reading.
                const told = this.transcript.entries.filter(entry => entry.kind === "plugin");
                await this.reload();
                this.patch(told.map(entry => this.appended(entry, MESSAGES)));
                if (event.type === "error") {
                    this.notice("Error", `⚠️ **The turn failed:** ${event.error ?? ""}`, true);
                } else if (event.status === "cancelled") {
                    this.notice("Cancelled", "The turn was cancelled.");
                }
                // A message that waited for this turn to end starts the next one, whose frames say so.
                return this.setBusy(false);
            default:
                // A turn that begins took its message out of those that wait.
                if (!replayed && !this.busy && this.waiting.length) await this.refreshWaiting();
                if (!replayed) this.setBusy(true);
                this.patch(this.transcript.apply(event, replayed).flatMap(change => this.redrawn(change)));
                if (event.type === "steered") await this.refreshWaiting();
        }
    }

    /** Reads the session again and draws it all: what the frames built is replaced by what is stored. */
    private async reload(): Promise<void> {
        const [session, conversation, memory, waiting, attachments] = await Promise.all([
            this.api.session(this.sessionId), this.conversationReader.read(this.sessionId),
            this.api.workingMemory(this.sessionId).catch(() => null), this.api.waitingMessages(this.sessionId),
            this.api.attachments(this.sessionId),
        ]);
        if (this.agent === undefined) {
            this.agent = session.agentId ? await this.api.agents.get(session.agentId).catch(() => null) : null;
            const running = await this.api.sessionAgent(this.sessionId).catch(() => null);
            this.agentName = running?.name ?? this.agent?.definition.name ?? "Assistant";
            this.entryRenderer = new EntryRenderer(this.agentName);
        }
        this.session = session;
        this.memory = memory;
        this.waiting = waiting;
        this.attachments = attachments;
        this.transcript = Transcript.of(conversation, this.pluginCardRegistry);
        this.patch([
            { op: "REPLACE", targetId: MESSAGES, node: this.messages() },
            { op: "REPLACE", targetId: QUESTIONS, node: this.questionList() },
            { op: "REPLACE", targetId: WAITING, node: waitingList(waiting) },
            { op: "REPLACE", targetId: ATTACHMENTS, node: attachmentList(attachments) },
        ]);
    }

    private async refreshWaiting(): Promise<void> {
        this.waiting = await this.api.waitingMessages(this.sessionId);
        this.patch([{ op: "REPLACE", targetId: WAITING, node: waitingList(this.waiting) }]);
    }

    private async refreshAttachments(): Promise<void> {
        this.attachments = await this.api.attachments(this.sessionId);
        this.patch([{ op: "REPLACE", targetId: ATTACHMENTS, node: attachmentList(this.attachments) }]);
    }

    private redrawn(change: Change): UiPatchOperation[] {
        switch (change.op) {
            case "append":
                return [this.appended(change.entry, change.into ? childListId(change.into) : MESSAGES)];
            case "update":
                return this.entryRenderer.update(change.entry);
            case "remove":
                return [{ op: "REMOVE", targetId: change.entry.id }];
        }
    }

    /** A list takes the rows of a list that is appended to it. */
    private appended(entry: Entry, listId: string): UiPatchOperation {
        return { op: "APPEND", targetId: listId, node: { type: "list", id: `${entry.id}-row`, items: [this.entryRenderer.item(entry)] } };
    }

    private notice(label: string, text: string, failed = false): void {
        this.patch([this.appended({ kind: "notice", id: `notice-${++this.drawn}`, label, text, failed }, MESSAGES)]);
    }

    /** Sends what was typed: into the running turn, or as a turn of its own, which waits while another runs. */
    private async send(text: string, as: "steer" | "turn", parts: FilePart[] = []): Promise<void> {
        const message = text.trim();
        if (!message) return;
        const waits = this.busy;
        if (as === "steer") {
            await this.api.steer(this.sessionId, message);
        } else {
            // A message sent while a turn runs is answered only when its own turn begins: until then it waits.
            const sent = this.api.sendMessage(this.sessionId, message, parts);
            await (waits ? Promise.race([sent, new Promise(shown => setTimeout(shown, QUEUED_AFTER_MILLIS))]) : sent);
            sent.catch(error => this.refused(error));
        }
        this.patch([{ op: "REPLACE", targetId: FORM, node: form(this.busy) }]);
        if (waits) return this.refreshWaiting();
        this.patch([this.appended({ kind: "user", id: `said-${++this.drawn}`, text: message }, MESSAGES)]);
        this.setBusy(true);
        // The files attached so far went along with the message.
        await this.refreshAttachments();
    }

    private async answer(url: string, payload: Record<string, unknown> | null): Promise<void> {
        const { interruptionId, approved, remember } = answerOf(url);
        const text = typeof payload?.["text"] === "string" ? payload["text"] : undefined;
        await this.api.answerInterruption(this.sessionId, interruptionId, { approved, remember, text });
    }

    private async deleteFrom(sequence: number): Promise<void> {
        await this.api.deleteMessagesFrom(this.sessionId, sequence);
        await this.reload();
    }

    /** Drops the message and what followed it, and sends it again as it was, its pictures and documents included. */
    private async regenerate(sequence: number): Promise<void> {
        const said = this.transcript.entries.find((entry): entry is SaidEntry =>
            entry.kind === "user" && entry.sequence === sequence);
        if (!said) return;
        await this.deleteFrom(sequence);
        const parts = (said.media ?? []).filter(media => media.fileId)
            .map((media): FilePart => ({ kind: media.image ? "image" : "file", fileId: media.fileId! }));
        await this.send(said.text, "turn", parts);
    }

    /** Hands the whole result of a tool call to the browser as a file. */
    private download(entryId: string): void {
        const entry = this.transcript.find(entryId);
        if (entry?.kind !== "tool" || entry.result === undefined) return;
        const link = document.createElement("a");
        link.href = URL.createObjectURL(new Blob([entry.result], { type: "text/plain" }));
        link.download = `${entry.toolName}-result.txt`;
        link.click();
        URL.revokeObjectURL(link.href);
    }

    private refused(error: unknown): void {
        const message = error instanceof ApiError ? error.message : String(error);
        this.bus.applyPatch({ patches: [], toasts: [{ level: "ERROR", message, durationMs: 6000 }] });
    }

    private setBusy(busy: boolean): void {
        if (this.busy === busy) return;
        this.busy = busy;
        this.patch([STOP, QUEUE].map(id => ({ op: "MERGE", targetId: id, attributes: { enabled: busy } })));
    }

    private patch(patches: UiPatchOperation[]): void {
        if (patches.length) this.bus.applyPatch({ patches });
    }

    private messages(): UiNode {
        const title = this.session?.title?.trim();
        const badge = [title ? this.agentName : null, this.session?.agentChangedInSession ? "changed in this chat" : null]
            .filter(Boolean).join(" · ");
        return {
            type: "list", id: MESSAGES, cssClass: "chat-container", title: title || this.agentName,
            icon: this.agent?.icon || "bot",
            headerExtra: {
                type: "stack", id: `${MESSAGES}-tools`, direction: "HORIZONTAL", cssClass: "chat-header-tools",
                children: [
                    ...(badge ? [{ type: "text", id: `${MESSAGES}-agent`, text: badge, cssClass: "chat-agent-badge" } as UiNode] : []),
                    ...tokenUsage(`${MESSAGES}-tok`, this.memory),
                ],
            },
            items: this.transcript.entries.length ? this.transcript.entries.map(entry => this.entryRenderer.item(entry))
                : [this.agent?.welcomeMessage?.trim()
                    ? { type: "item", id: "welcome", label: this.agentName,
                        content: { type: "markdown", id: "welcome-md", content: this.agent.welcomeMessage } as unknown as UiNode }
                    : { type: "item", id: "empty", label: "No messages yet",
                        description: "Type a message below to start the conversation." }],
        };
    }

    private questionList(): UiNode {
        return {
            type: "list", id: QUESTIONS, cssClass: "chat-container chat-questions",
            items: [...this.questions.values()].map(interruptionCard),
        };
    }
}
