import type { ManagedMessage, ToolCall, TurnEvent } from "../api/types";

/** One thing a conversation shows: what was said, what the model thought, a tool call, a sub-agent's run. */
export type Entry = SaidEntry | ThinkingEntry | ToolEntry | SubAgentEntry | NoticeEntry;

export interface SaidEntry {
    kind: "user" | "assistant";
    id: string;
    text: string;
    sentAt?: string;
    /** Said into a running turn. */
    steering?: boolean;
}

export interface ThinkingEntry {
    kind: "thinking";
    id: string;
    text: string;
    running: boolean;
    durationMillis?: number;
}

export interface ToolEntry {
    kind: "tool";
    id: string;
    callId: string;
    toolName: string;
    arguments: unknown;
    running: boolean;
    failed?: boolean;
    result?: string;
    durationMillis?: number;
}

export interface SubAgentEntry {
    kind: "subAgent";
    id: string;
    taskId: string;
    agentName: string;
    subSessionId?: string;
    running: boolean;
    failed?: boolean;
    answer?: string;
    children: Entry[];
}

export interface NoticeEntry {
    kind: "notice";
    id: string;
    label: string;
    text: string;
    failed?: boolean;
}

/** What a frame did to the transcript, so a view redraws that and nothing else. */
export type Change =
    | { op: "append"; entry: Entry; into?: SubAgentEntry }
    | { op: "update"; entry: Entry }
    | { op: "remove"; entry: Entry };

/** What is open in one place a turn writes to: the conversation itself, or a sub-agent's card. */
interface Scope {
    into?: SubAgentEntry;
    text?: SaidEntry;
    thinking?: ThinkingEntry;
}

const SUB_AGENT_TOOLS = new Set(["run_agent", "run_agents"]);

/**
 * A session's conversation as entries: read from its stored messages, then kept up by the frames of its
 * stream. A turn that ends is read from the messages again, so what the frames built only has to hold until
 * then.
 */
export class Transcript {

    readonly entries: Entry[] = [];
    private readonly tools = new Map<string, ToolEntry>();
    private readonly subAgents = new Map<string, SubAgentEntry>();
    private readonly scopes = new Map<string, Scope>();
    private live = 0;

    static of(messages: ManagedMessage[]): Transcript {
        const transcript = new Transcript();
        [...messages].sort((a, b) => a.sequence - b.sequence).forEach(stored => transcript.read(stored));
        return transcript;
    }

    private read(stored: ManagedMessage): void {
        const message = stored.message;
        const text = message.content.map(part => part.text ?? "").join("");
        switch (message.type) {
            case "user":
                this.entries.push({
                    kind: "user", id: stored.id, text, sentAt: stored.sentAt,
                    steering: message.metadata["steering"] === true,
                });
                break;
            case "assistant":
            case "tool_call": {
                const thought = storedThought(stored);
                if (thought) this.entries.push(thought);
                if (message.type === "assistant" || text.trim()) {
                    this.entries.push({ kind: "assistant", id: stored.id, text, sentAt: stored.sentAt });
                }
                for (const call of message.toolCalls ?? []) this.addTool(call, this.entries);
                break;
            }
            case "tool_result": {
                const tool = this.tools.get(String(message.metadata["callId"] ?? ""));
                if (!tool) break;
                tool.running = false;
                tool.result = text;
                tool.failed = message.metadata["failed"] === true || text.startsWith("Error:");
                tool.durationMillis = stored.durationMillis ?? undefined;
                break;
            }
        }
    }

    private addTool(call: ToolCall, target: Entry[]): ToolEntry {
        const subAgent = SUB_AGENT_TOOLS.has(call.tool ?? call.toolName);
        const tool: ToolEntry = {
            kind: "tool", id: `tool-${call.callId}`, callId: call.callId,
            toolName: subAgent ? `↳ ${subAgentNames(call.arguments) ?? "sub-agent"}` : call.toolName,
            arguments: call.arguments, running: true,
        };
        this.tools.set(call.callId, tool);
        target.push(tool);
        return tool;
    }

    /**
     * Takes one frame of a turn in. A replayed frame tells of something that happened before the messages
     * were read: what it closes is in the messages already, so it is taken away instead of kept.
     */
    apply(event: TurnEvent, replayed = false, scopeKey = ""): Change[] {
        const scope = this.scope(scopeKey);
        switch (event.type) {
            case "token":
                if (scope.into) return this.close(scope, replayed, true);
                return [...this.close(scope, replayed, true), this.grow(scope, "text", event.text ?? "")];
            case "thinking":
                return [this.grow(scope, "thinking", event.text ?? "")];
            case "tool_call_started": {
                const closed = this.close(scope, replayed);
                // A sub-agent's run is told by its own frames, which draw its card.
                if (this.tools.has(event.callId!) || SUB_AGENT_TOOLS.has(event.toolName!)) return closed;
                const target = scope.into?.children ?? this.entries;
                const tool = this.addTool(
                    { callId: event.callId!, toolName: event.toolName!, arguments: event.arguments }, target);
                return [...closed, { op: "append", entry: tool, into: scope.into }];
            }
            case "tool_call_result":
            case "tool_call_failed": {
                const tool = this.tools.get(event.callId!);
                if (!tool) return [];
                tool.running = false;
                tool.failed = event.type === "tool_call_failed";
                tool.result = tool.failed ? event.error : String(event.result ?? "");
                tool.durationMillis = event.durationMillis;
                return [{ op: "update", entry: tool }];
            }
            case "steered": {
                const said: SaidEntry = { kind: "user", id: event.messageId!, text: event.text ?? "", steering: true };
                this.entries.push(said);
                return [{ op: "append", entry: said }];
            }
            case "sub_agent_started": {
                // A run that began before the messages were read stands there as its call.
                if (replayed || this.subAgents.has(event.taskId!)) return [];
                const subAgent: SubAgentEntry = {
                    kind: "subAgent", id: `sub-${event.taskId}`, taskId: event.taskId!,
                    agentName: event.agentName ?? "sub-agent", subSessionId: event.subSessionId,
                    running: true, children: [],
                };
                this.subAgents.set(subAgent.taskId, subAgent);
                this.scopes.set(subAgent.taskId, { into: subAgent });
                this.entries.push(subAgent);
                return [{ op: "append", entry: subAgent }];
            }
            case "sub_agent_event":
                return this.subAgents.has(event.taskId!) && event.event
                    ? this.apply(event.event, replayed, event.taskId) : [];
            case "sub_agent_done": {
                const subAgent = this.subAgents.get(event.taskId!);
                if (!subAgent) return [];
                const closed = this.close(this.scope(subAgent.taskId), replayed);
                subAgent.running = false;
                subAgent.failed = event.status === "failed";
                subAgent.answer = subAgent.failed ? `Error: ${event.error ?? ""}` : event.text ?? "";
                return [...closed, { op: "update", entry: subAgent }];
            }
            default:
                return [];
        }
    }

    private scope(key: string): Scope {
        let scope = this.scopes.get(key);
        if (!scope) this.scopes.set(key, scope = {});
        return scope;
    }

    /** Adds to the text or the thought that is being written in the scope, starting one where none is. */
    private grow(scope: Scope, what: "text" | "thinking", text: string): Change {
        const open = scope[what];
        if (open) {
            open.text += text;
            return { op: "update", entry: open };
        }
        const id = `live-${what}-${++this.live}`;
        let entry: SaidEntry | ThinkingEntry;
        if (what === "text") {
            entry = scope.text = { kind: "assistant", id, text };
        } else {
            entry = scope.thinking = { kind: "thinking", id, text, running: true };
        }
        (scope.into?.children ?? this.entries).push(entry);
        return { op: "append", entry, into: scope.into };
    }

    /** Ends what is being written in the scope: the thought always, the text unless more of it follows. */
    private close(scope: Scope, replayed: boolean, keepText = false): Change[] {
        const changes: Change[] = [];
        if (scope.thinking) {
            scope.thinking.running = false;
            changes.push(replayed ? this.drop(scope.thinking, scope) : { op: "update", entry: scope.thinking });
            scope.thinking = undefined;
        }
        if (scope.text && !keepText) {
            if (replayed) changes.push(this.drop(scope.text, scope));
            scope.text = undefined;
        }
        return changes;
    }

    private drop(entry: Entry, scope: Scope): Change {
        const from = scope.into?.children ?? this.entries;
        from.splice(from.indexOf(entry), 1);
        return { op: "remove", entry };
    }
}

function storedThought(stored: ManagedMessage): ThinkingEntry | null {
    const metadata = stored.message.metadata;
    const id = `think-${stored.id}`;
    if (typeof metadata["thinking"] === "string" && metadata["thinking"].trim()) {
        const millis = metadata["thinkingMs"];
        return {
            kind: "thinking", id, text: metadata["thinking"], running: false,
            durationMillis: typeof millis === "number" ? millis : undefined,
        };
    }
    const blocks = metadata["llm.thinkingBlocks"];
    if (stored.message.type !== "tool_call" || !Array.isArray(blocks)) return null;
    const text = blocks.map(block => (typeof block?.text === "string" ? block.text.trim() : ""))
        .filter(Boolean).join("\n\n");
    return text ? { kind: "thinking", id, text, running: false } : null;
}

function subAgentNames(args: unknown): string | null {
    const call = (args ?? {}) as { name?: unknown; tasks?: { name?: unknown }[] };
    const names = [call.name, ...(Array.isArray(call.tasks) ? call.tasks.map(task => task?.name) : [])]
        .filter((name): name is string => typeof name === "string" && name.trim().length > 0);
    return names.length ? names.join(", ") : null;
}
