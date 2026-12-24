import type { UiListItem, UiNode, UiPatchOperation } from "@mindconnect-ai/mc-semantic-ui-core/model";
import { fenced, safe } from "./markdown";
import type { Entry, SubAgentEntry, ThinkingEntry, ToolEntry } from "./transcript";

/** A node of the markdown extension, which the core model does not list. */
type AnyNode = UiNode | { type: string; [field: string]: unknown };

const SHOWN_OUTPUT_CHARS = 10_000;

/** Draws the entries of a conversation as rows of its list, and says how a changed entry is redrawn in place. */
export class EntryRenderer {

    constructor(private readonly agentName: string) {
    }

    item(entry: Entry): UiListItem {
        switch (entry.kind) {
            case "user":
                return this.said(entry.id, `You${time(entry.sentAt)}`, userText(entry.text, entry.steering), "user-message");
            case "assistant":
                return this.said(entry.id, `${this.agentName}${time(entry.sentAt)}`, safe(entry.text) || "…", "bot-message");
            case "notice":
                return this.said(entry.id, entry.label, entry.text, entry.failed ? "bot-message error-message" : "bot-message");
            case "thinking":
                return card(entry.id, thinkingHeader(entry), thinkingBody(entry));
            case "tool":
                return card(entry.id, toolHeader(entry), toolBody(entry));
            case "subAgent":
                return card(entry.id, subAgentHeader(entry), {
                    type: "stack", id: `${entry.id}-stack`,
                    children: [
                        { type: "list", id: childListId(entry), cssClass: "sub-agent-children",
                            items: entry.children.map(child => this.item(child)) },
                        ...(entry.running ? [] : [subAgentAnswer(entry)]),
                    ],
                } as UiNode);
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
                return [summary(entry.id, subAgentHeader(entry)),
                    { op: "APPEND", targetId: `${entry.id}-stack`, node: subAgentAnswer(entry) }];
            default:
                return [replace(this.item(entry).content as AnyNode)];
        }
    }

    private said(id: string, label: string, content: string, cssClass: string): UiListItem {
        return { type: "item", id, label, content: markdown(`msg-${id}`, content, cssClass) };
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

function summary(id: string, header: string): UiPatchOperation {
    return replace({ type: "text", id: `${id}-summary`, text: header });
}

function replace(node: AnyNode): UiPatchOperation {
    return { op: "REPLACE", targetId: String(node.id), node };
}

function markdown(id: string, content: string, cssClass: string): UiNode {
    return { type: "markdown", id, content, cssClass } as unknown as UiNode;
}

function userText(text: string, steering?: boolean): string {
    return steering ? `${safe(text)}\n\n*sent during the turn*` : safe(text);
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
    const took = entry.durationMillis === undefined ? "" : `  (${entry.durationMillis} ms)`;
    return `${entry.failed ? "✗" : "✓"} ${entry.toolName}${took}`;
}

function toolBody(entry: ToolEntry): AnyNode {
    const parts: string[] = [];
    const input = entry.arguments === undefined ? "" : JSON.stringify(entry.arguments, null, 2);
    if (input) parts.push(`**Input**\n\n${fenced(input)}`);
    if (entry.result) {
        const more = entry.result.length - SHOWN_OUTPUT_CHARS;
        parts.push(`**Output**\n\n${fenced(entry.result.slice(0, SHOWN_OUTPUT_CHARS))}`
            + (more > 0 ? `\n\n… ${more.toLocaleString("en")} more characters.` : ""));
    }
    return markdown(`${entry.id}-md`, parts.join("\n\n") || "_(no input/output)_", "task-card-body");
}

function subAgentHeader(entry: SubAgentEntry): string {
    if (entry.running) return `⧖ ↳ ${entry.agentName} — running…`;
    return `${entry.failed ? "✗" : "✓"} ↳ ${entry.agentName}`;
}

function subAgentAnswer(entry: SubAgentEntry): AnyNode {
    return markdown(`${entry.id}-answer`, entry.answer ? safe(entry.answer) : "_Sub-agent finished (no text output)._",
        "sub-agent-answer bot-message");
}
