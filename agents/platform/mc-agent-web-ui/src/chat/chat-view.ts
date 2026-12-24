import type { SuiEventBus } from "@mindconnect-ai/mc-semantic-ui-core/eventbus";
import type { UiNode, UiPatchOperation } from "@mindconnect-ai/mc-semantic-ui-core/model";
import type { Api } from "../api/api";
import { ApiError } from "../api/http";
import type { FrameStream } from "../api/sse";
import type { Interruption, StreamFrame } from "../api/types";
import { childListId, EntryRenderer } from "./entry-node";
import { ANSWER_HANDLER, answerOf, cardId, interruptionCard } from "./interruption-node";
import { type Change, type Entry, Transcript } from "./transcript";

const MESSAGES = "chat-messages";
const QUESTIONS = "chat-questions";
const FORM = "chat-form";
const STOP = "chat-stop";
const SEND_HANDLER = "chat.send";
const STOP_HANDLER = "chat.stop";

/**
 * The conversation of one session, drawn in the browser: its stored messages as a list, kept up by the
 * session's stream while a turn runs, with the questions a turn waits on and the form that sends a message.
 */
export class ChatView {

    private transcript = new Transcript();
    private entryRenderer = new EntryRenderer("Assistant");
    private readonly questions = new Map<string, Interruption>();
    private stream?: FrameStream;
    /** Frames are taken in one after the other, also while the messages are being read again. */
    private work: Promise<void> = Promise.resolve();
    private latestSequence = 0;
    private liveTurnId?: string;
    private busy = false;
    private said = 0;

    constructor(private readonly api: Api, private readonly bus: SuiEventBus, private readonly sessionId: string) {
        bus.registerClientHandler(SEND_HANDLER, ctx => this.send(String(ctx.payload?.["message"] ?? "")));
        bus.registerClientHandler(STOP_HANDLER, () => this.api.cancelTurn(this.sessionId));
        bus.registerClientHandler(ANSWER_HANDLER, ctx => this.answer(ctx.trigger.url ?? "", ctx.payload));
    }

    /** The page before anything is read; {@link #open} fills it. */
    page(): UiNode {
        return {
            type: "stack", id: "chat-conversation", cssClass: "chat-conversation",
            children: [
                { type: "stack", id: "chat-feed", cssClass: "chat-feed", children: [this.messages(), this.questionList()] },
                this.form(),
            ],
        };
    }

    async open(): Promise<void> {
        const session = await this.api.session(this.sessionId);
        if (session.agentId) {
            const agent = await this.api.agents.get(session.agentId).catch(() => null);
            if (agent) this.entryRenderer = new EntryRenderer(agent.definition.name);
        }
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
                return this.patch([{ op: "REMOVE", targetId: cardId(event.interruptionId!) }]);
            case "done":
            case "error":
                if (replayed) return;
                await this.reload();
                if (event.type === "error") {
                    this.notice("Error", `⚠️ **The turn failed:** ${event.error ?? ""}`, true);
                } else if (event.status === "cancelled") {
                    this.notice("Cancelled", "The turn was cancelled.");
                }
                return this.setBusy(false);
            default:
                if (!replayed) this.setBusy(true);
                this.patch(this.transcript.apply(event, replayed).flatMap(change => this.drawn(change)));
        }
    }

    /** Reads the messages again and draws them all: what the frames built is replaced by what is stored. */
    private async reload(): Promise<void> {
        this.transcript = Transcript.of(await this.api.messages(this.sessionId));
        this.patch([
            { op: "REPLACE", targetId: MESSAGES, node: this.messages() },
            { op: "REPLACE", targetId: QUESTIONS, node: this.questionList() },
        ]);
    }

    private drawn(change: Change): UiPatchOperation[] {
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
        this.patch([this.appended({ kind: "notice", id: `notice-${++this.said}`, label, text, failed }, MESSAGES)]);
    }

    private async send(text: string): Promise<void> {
        const message = text.trim();
        if (!message) return;
        try {
            if (this.busy) {
                await this.api.steer(this.sessionId, message);
            } else {
                await this.api.sendMessage(this.sessionId, message);
                this.patch([this.appended({ kind: "user", id: `said-${++this.said}`, text: message }, MESSAGES)]);
                this.setBusy(true);
            }
            this.patch([{ op: "REPLACE", targetId: FORM, node: this.form() }]);
        } catch (error) {
            this.refused(error);
        }
    }

    private async answer(url: string, payload: Record<string, unknown> | null): Promise<void> {
        const { interruptionId, approved, remember } = answerOf(url);
        const text = typeof payload?.["text"] === "string" ? payload["text"] : undefined;
        try {
            await this.api.answerInterruption(this.sessionId, interruptionId, { approved, remember, text });
        } catch (error) {
            this.refused(error);
        }
    }

    private refused(error: unknown): void {
        const message = error instanceof ApiError ? error.message : String(error);
        this.bus.applyPatch({ patches: [], toasts: [{ level: "ERROR", message, durationMs: 6000 }] });
    }

    private setBusy(busy: boolean): void {
        if (this.busy === busy) return;
        this.busy = busy;
        this.patch([{ op: "MERGE", targetId: STOP, attributes: { enabled: busy } }]);
    }

    private patch(patches: UiPatchOperation[]): void {
        if (patches.length) this.bus.applyPatch({ patches });
    }

    private messages(): UiNode {
        const items = this.transcript.entries.map(entry => this.entryRenderer.item(entry));
        return {
            type: "list", id: MESSAGES, cssClass: "chat-container",
            items: items.length ? items : [{
                type: "item", id: "empty", label: "No messages yet",
                description: "Type a message below to start the conversation.",
            }],
        };
    }

    private questionList(): UiNode {
        return {
            type: "list", id: QUESTIONS, cssClass: "chat-container chat-questions",
            items: [...this.questions.values()].map(interruptionCard),
        };
    }

    private form(): UiNode {
        return {
            type: "form", id: FORM, cssClass: "chat-form",
            fields: [{ type: "field", id: "message", label: "Message", fieldType: "TEXTAREA", editable: true,
                placeholder: "Type a message…" }],
            actions: [
                { type: "action", id: STOP, label: "Stop", icon: "stop", appearance: "ICON", style: "DANGER",
                    enabled: this.busy, onClick: { behavior: "INVOKE", handler: STOP_HANDLER } },
                { type: "action", id: "chat-send", label: "Send", icon: "send", appearance: "ICON", style: "PRIMARY",
                    onClick: { behavior: "INVOKE", handler: SEND_HANDLER, payload: FORM } },
            ],
        };
    }
}
