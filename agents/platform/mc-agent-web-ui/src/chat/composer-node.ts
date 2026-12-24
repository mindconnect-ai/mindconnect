import type { UiListItem, UiNode } from "@mindconnect-ai/mc-semantic-ui-core/model";
import type { AttachedFile, WaitingMessage, WorkingMemory } from "../api/types";

export const FORM = "chat-form";
export const STOP = "chat-stop";
export const QUEUE = "chat-queue";
export const WAITING = "chat-waiting";
export const ATTACHMENTS = "chat-attachments";

export const SEND_HANDLER = "chat.send";
export const QUEUE_HANDLER = "chat.queue";
export const STOP_HANDLER = "chat.stop";
export const WITHDRAW_HANDLER = "chat.withdraw";
export const ATTACH_HANDLER = "chat.attach";
export const DETACH_HANDLER = "chat.detach";

const SHOWN_WAITING_CHARS = 80;

/** The form a message is typed into; while a turn runs it can be stopped, said into, or followed by the message. */
export function form(busy: boolean): UiNode {
    return {
        type: "form", id: FORM, cssClass: "chat-form",
        fields: [{ type: "field", id: "message", label: "Message", fieldType: "TEXTAREA", editable: true,
            placeholder: "Type a message…" }],
        actions: [
            { type: "action", id: STOP, label: "Stop", icon: "stop", appearance: "ICON", style: "DANGER",
                enabled: busy, onClick: { behavior: "INVOKE", handler: STOP_HANDLER } },
            { type: "action", id: QUEUE, label: "Send after this turn", icon: "list-end", appearance: "ICON",
                enabled: busy, onClick: { behavior: "INVOKE", handler: QUEUE_HANDLER, payload: FORM } },
            { type: "action", id: "chat-send", label: "Send", icon: "send", appearance: "ICON", style: "PRIMARY",
                onClick: { behavior: "INVOKE", handler: SEND_HANDLER, payload: FORM } },
        ],
    };
}

/** What waits to be taken up, each with the button that takes it back. */
export function waitingList(waiting: WaitingMessage[]): UiNode {
    return {
        type: "list", id: WAITING, cssClass: "chat-waiting",
        items: waiting.map((message): UiListItem => {
            const line = message.content.map(part => part.text ?? "").join("").trim().replace(/\s+/g, " ");
            const shown = line.length <= SHOWN_WAITING_CHARS ? line : `${line.slice(0, SHOWN_WAITING_CHARS)}…`;
            return {
                type: "item", id: `${WAITING}-${message.id}`,
                label: (message.kind === "steering" ? "↪ Waiting for the next step: " : "⏭ After this turn: ") + shown,
                actions: [{ type: "action", id: `withdraw-${message.id}`, label: "Take back", icon: "x", appearance: "ICON",
                    onClick: { behavior: "INVOKE", handler: WITHDRAW_HANDLER, url: message.id } }],
            };
        }),
    };
}

/** The files attached to the session, each with the button that takes it away, and the zone that adds one. */
export function attachmentList(attachments: AttachedFile[]): UiNode {
    return {
        type: "stack", id: ATTACHMENTS, cssClass: "chat-attachments",
        children: [
            {
                type: "list", id: `${ATTACHMENTS}-list`,
                items: attachments.map((file): UiListItem => ({
                    type: "item", id: `attachment-${file.name}`, label: file.name, icon: "paperclip",
                    description: size(file.sizeBytes),
                    actions: [{ type: "action", id: `detach-${file.name}`, label: "Remove", icon: "x", appearance: "ICON",
                        onClick: { behavior: "INVOKE", handler: DETACH_HANDLER, url: file.name } }],
                })),
            },
            { type: "upload", id: `${ATTACHMENTS}-zone`, multiple: true, buttonLabel: "Attach a file",
                dropText: "or drop it here", onUpload: { behavior: "INVOKE", handler: ATTACH_HANDLER } },
        ],
    };
}

/** How full the model's context is; nothing while nothing was counted. */
export function tokenUsage(id: string, memory: WorkingMemory | null): UiNode[] {
    const used = memory?.totalTokens ?? 0;
    const max = memory?.contextWindowTokens ?? 0;
    if (used <= 0) return [];
    if (max <= 0) return [{ type: "text", id: `${id}-label`, text: `${used.toLocaleString("en")} tok`, cssClass: "chat-token-text" }];
    const percent = 100 * used / max;
    return [{
        type: "stack", id, direction: "HORIZONTAL", gap: 8, cssClass: "chat-token-usage",
        children: [
            { type: "progress", id: `${id}-bar`, value: used, max, showValue: false,
                status: percent >= 90 ? "ERROR" : percent >= 75 ? "WARNING" : "NORMAL" },
            { type: "text", id: `${id}-label`, cssClass: "chat-token-text",
                text: `${used.toLocaleString("en")} / ${max.toLocaleString("en")} tok (${percent.toFixed(1)}%)` },
        ],
    }];
}

function size(bytes: number): string {
    return bytes < 1024 ? `${bytes} B` : bytes < 1024 * 1024 ? `${(bytes / 1024).toFixed(1)} KB`
        : `${(bytes / 1024 / 1024).toFixed(1)} MB`;
}
