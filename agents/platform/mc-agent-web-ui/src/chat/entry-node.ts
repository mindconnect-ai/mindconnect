import type { UiAction, UiListItem, UiNode, UiPatchOperation } from "@mindconnect-ai/mc-semantic-ui-core/model";
import { fenced, safe } from "./markdown";
import {
    type Entry, type PluginEntry, REFUSAL_START, type SaidEntry, type SubAgentEntry, type ThinkingEntry, type ToolEntry,
} from "./transcript";

/** A node of the markdown extension, which the core model does not list. */
type AnyNode = UiNode | { type: string; [field: string]: unknown };

/** The client handlers a row's buttons name; the message or the call travels in the trigger's `url`. */
export const REGENERATE_HANDLER = "chat.regenerate";
export const DELETE_HANDLER = "chat.delete";
export const DOWNLOAD_HANDLER = "chat.download";

export const SHOWN_OUTPUT_CHARS = 10_000;

/** Draws the entries of a conversation as rows of its list, and says how a changed entry is redrawn in place. */
export class EntryRenderer {

    constructor(private readonly agentName: string) {
    }

    item(entry: Entry): UiListItem {
        switch (entry.kind) {
            case "user":
                return entry.speaker
                    ? this.said(entry, entry.speaker, safe(entry.text), "bot-message sub-agent-message")
                    : this.said(entry, "You", userText(entry), "user-message");
            case "assistant":
                return this.said(entry, this.agentName, assistantText(entry), "bot-message");
            case "notice":
                return {
                    type: "item", id: entry.id, label: entry.label,
                    content: markdown(`msg-${entry.id}`, entry.text,
                        entry.failed ? "bot-message error-message" : entry.label ? "bot-message" : "reshown-message"),
                };
            case "thinking":
                return card(entry.id, thinkingHeader(entry), thinkingBody(entry));
            case "tool":
                return card(entry.id, toolHeader(entry), toolBody(entry));
            case "subAgent":
                return card(entry.id, subAgentHeader(entry), this.subAgentBody(entry));
            case "plugin":
                return card(entry.id, entry.header, pluginBody(entry));
        }
    }

    /** The patch that redraws a changed entry: its body and its summary, never the row, which may be folded. */
    update(entry: Entry): UiPatchOperation[] {
        switch (entry.kind) {
            case "thinking":
                return [summary(entry.id, thinkingHeader(entry)), replace(thinkingBody(entry))];
            case "tool":
                return [summary(entry.id, toolHeader(entry)), replace(toolBody(entry))];
            case "subAgent":
                return [summary(entry.id, subAgentHeader(entry)), replace(this.subAgentBody(entry))];
            case "plugin":
                return [summary(entry.id, entry.header), replace(pluginBody(entry))];
            default:
                return [replace(this.item(entry).content as AnyNode)];
        }
    }

    /** A message with what can be done from it: answer it again, or drop it and what follows. */
    private said(entry: SaidEntry, speaker: string, content: string, cssClass: string): UiListItem {
        const actions: UiAction[] = [];
        if (entry.sequence !== undefined) {
            if (entry.kind === "user" && !entry.speaker) {
                actions.push(messageAction(`regen-${entry.id}`, "Regenerate", "refresh-cw", REGENERATE_HANDLER, entry,
                    "Delete the response(s) after this message and generate a new one?"));
            }
            actions.push({ ...messageAction(`delete-${entry.id}`, "Delete from here", "trash-2", DELETE_HANDLER, entry,
                "Delete this message and all following messages?"), style: "DANGER" });
        }
        return {
            type: "item", id: entry.id, label: `${speaker}${time(entry.sentAt)}`,
            content: markdown(`msg-${entry.id}`, content, cssClass), actions,
        };
    }

    private subAgentBody(entry: SubAgentEntry): AnyNode {
        const parts: AnyNode[] = [
            { type: "link", id: `${entry.id}-open`, href: `#${entry.subSessionId}`, label: "↗ Open sub-agent session" },
        ];
        if (entry.input?.trim()) {
            parts.push(markdown(`${entry.id}-io`, `**Input**\n\n${fenced(entry.input)}`, "task-card-body"));
        }
        parts.push({ type: "list", id: childListId(entry), cssClass: "sub-agent-children",
            items: entry.children.map(child => this.item(child)) });
        if (!entry.running) {
            parts.push(markdown(`${entry.id}-answer`,
                entry.answer?.trim() ? safe(entry.answer) : "_Sub-agent finished (no text output)._",
                "sub-agent-answer bot-message"));
        }
        return { type: "stack", id: `${entry.id}-stack`, children: parts };
    }
}

export function childListId(subAgent: SubAgentEntry): string {
    return `${subAgent.id}-children`;
}

/** A row that folds; whether it is open is the reader's choice, so no redraw closes it. */
function card(id: string, header: string, body: AnyNode): UiListItem {
    return {
        type: "item", id, label: "", content: body as UiNode,
        collapseSummary: header, collapseSummaryId: `${id}-summary`, collapseClientControlled: true, collapseOpen: false,
    };
}

function messageAction(id: string, label: string, icon: string, handler: string, entry: SaidEntry, confirm: string): UiAction {
    return {
        type: "action", id, label, icon, appearance: "ICON", confirm,
        onClick: { behavior: "INVOKE", handler, url: String(entry.sequence) },
    };
}

function summary(id: string, header: string): UiPatchOperation {
    return replace({ type: "text", id: `${id}-summary`, text: header });
}

function replace(node: AnyNode): UiPatchOperation {
    return { op: "REPLACE", targetId: String(node.id), node };
}

function markdown(id: string, content: string, cssClass: string): UiNode {
    return { type: "markdown", id, content, cssClass } as unknown as UiNode;
}

/** A name inside markdown the chat writes itself: nothing in it may start a link, an emphasis or a tag. */
function plain(name: string): string {
    return safe(name.replace(/[[\]()*_`]/g, ""));
}

/** Where the bytes of a stored file are read. */
function contentUrl(fileId: string): string {
    return `/api/files/${encodeURIComponent(fileId)}/content`;
}

function userText(entry: SaidEntry): string {
    const parts: string[] = [];
    if (entry.attached?.length) parts.push(`📎 *${plain(entry.attached.join(", "))}*`);
    if (entry.detached?.length) parts.push(`🗑 *${plain(entry.detached.join(", "))} removed*`);
    parts.push(safe(entry.text));
    for (const media of entry.media ?? []) {
        if (media.image && media.fileId) {
            parts.push(`[![${plain(media.name)}](${contentUrl(media.fileId)})](${contentUrl(media.fileId)})`);
        } else {
            parts.push(`📄 *${plain(media.name)}*`);
        }
    }
    if (entry.steering) parts.push("↳ *sent during the turn*");
    return parts.join("\n\n");
}

function assistantText(entry: SaidEntry): string {
    const text = safe(entry.text) || "…";
    return entry.roundCap === undefined ? text
        : `${text}\n\nⓘ *Answered at the round cap of ${entry.roundCap} tool rounds; it may leave things open.*`;
}

function time(sentAt?: string): string {
    const at = sentAt ? new Date(sentAt) : new Date();
    return `  [${at.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" })}]`;
}

function thinkingHeader(entry: ThinkingEntry): string {
    if (entry.running) return "⧖ thinking…";
    return entry.durationMillis === undefined ? "✓ thought" : `✓ thought for ${(entry.durationMillis / 1000).toFixed(1)} s`;
}

function thinkingBody(entry: ThinkingEntry): AnyNode {
    return markdown(`${entry.id}-md`, safe(entry.text) || "…", "task-card-body thinking-card-body");
}

function toolHeader(entry: ToolEntry): string {
    if (entry.running) return `⧖ ${entry.toolName} — running…`;
    if (entry.failed && entry.approvalTimedOut) return `⊘ ${entry.toolName}  (approval timed out)`;
    if (entry.failed && entry.result?.startsWith(REFUSAL_START)) return `⊘ ${entry.toolName}  (not approved)`;
    const took = entry.durationMillis === undefined ? "" : `  (${entry.durationMillis} ms)`;
    return `${entry.failed ? "✗" : "✓"} ${entry.toolName}${took}`;
}

/** What went into the call and what came out; of a long result the beginning, with the whole of it to download. */
function toolBody(entry: ToolEntry): AnyNode {
    const parts: string[] = [];
    const input = entry.arguments === undefined ? "" : JSON.stringify(entry.arguments, null, 2);
    if (input) parts.push(`**Input**\n\n${fenced(input)}`);
    const more = (entry.result?.length ?? 0) - SHOWN_OUTPUT_CHARS;
    if (entry.result) {
        parts.push(`**Output**\n\n${fenced(entry.result.slice(0, SHOWN_OUTPUT_CHARS))}`
            + (more > 0 ? `\n\n… ${more.toLocaleString("en")} more characters.` : ""));
    }
    const children: AnyNode[] = [markdown(`${entry.id}-md`, parts.join("\n\n") || "_(no input/output)_", "task-card-body")];
    if (more > 0) {
        children.push({
            type: "action", id: `${entry.id}-download`, label: "Download the full result", appearance: "LINK",
            onClick: { behavior: "INVOKE", handler: DOWNLOAD_HANDLER, url: entry.id },
        });
    }
    return { type: "stack", id: `${entry.id}-body`, children };
}

function pluginBody(entry: PluginEntry): AnyNode {
    return markdown(`${entry.id}-md`, entry.body ?? "", "task-card-body");
}

function subAgentHeader(entry: SubAgentEntry): string {
    if (entry.running) return `⧖ ↳ ${entry.agentName} — running…`;
    return `${entry.failed ? "✗" : "✓"} ↳ ${entry.agentName}`;
}
