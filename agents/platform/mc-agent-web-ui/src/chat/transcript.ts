import type { ContentPart, ManagedMessage, ToolCall, TurnEvent } from "../api/types";
import { PluginCardRegistry } from "./plugin-card";

/** One thing a conversation shows: what was said, what the model thought, a tool call, a sub-agent's run. */
export type Entry = SaidEntry | ThinkingEntry | ToolEntry | SubAgentEntry | NoticeEntry | PluginEntry;

export interface SaidEntry {
    kind: "user" | "assistant";
    id: string;
    text: string;
    sentAt?: string;
    /** Where the message stands among the stored ones; absent while it is only on the screen. */
    sequence?: number;
    /** Who said it where that is neither the user nor the agent: a sub-agent that reported back. */
    speaker?: string;
    /** Said into a running turn. */
    steering?: boolean;
    /** The names of the files announced with the message, and of those taken away with it. */
    attached?: string[];
    detached?: string[];
    /** The pictures and documents sent in the message itself. */
    media?: { image: boolean; name: string; fileId?: string }[];
    /** The round cap the answer was given at. */
    roundCap?: number;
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
    /** Nobody answered the approval the call asked for. */
    approvalTimedOut?: boolean;
    result?: string;
    durationMillis?: number;
}

export interface SubAgentEntry {
    kind: "subAgent";
    id: string;
    agentName: string;
    subSessionId: string;
    running: boolean;
    failed?: boolean;
    input?: string;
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

/** The card an extension draws for an event of its plugin. */
export interface PluginEntry {
    kind: "plugin";
    id: string;
    header: string;
    body?: string;
}

/** What a session holds when it is read: its messages and the sessions its sub-agent calls started. */
export interface StoredConversation {
    messages: ManagedMessage[];
    subAgents: StoredSubAgent[];
}

export interface StoredSubAgent {
    callId: string;
    sessionId: string;
    agentName: string;
    running: boolean;
    conversation: StoredConversation;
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

/** Counted over all transcripts: a card kept on the page when the session is read again keeps its id to itself. */
let pluginCards = 0;

const SUB_AGENT_TOOLS = new Set(["run_agent", "run_agents"]);
const FROM_SUB_AGENT = /^\[(?:sub-agent session|Message from sub-session) ([^\]\n]+)]\n+/;
/** How the result of a call begins that the user did not approve. */
export const REFUSAL_START = "The user did not approve this call";

/**
 * A session's conversation as entries: read from what the session stores, then kept up by the frames of its
 * stream. A turn that ends is read from the store again, so what the frames built only has to hold until
 * then.
 */
export class Transcript {

    readonly entries: Entry[] = [];
    private readonly tools = new Map<string, ToolEntry>();
    private readonly subAgents = new Map<string, SubAgentEntry>();
    /** A sub-agent's card by the task its frames name; filled when its start is told. */
    private readonly tasks = new Map<string, SubAgentEntry>();
    private readonly scopes = new Map<string, Scope>();
    private readonly plugins = new Map<string, PluginEntry>();
    private live = 0;

    /** @param pluginCardRegistry what draws the events of plugins; an event nobody draws is passed by */
    constructor(private readonly pluginCardRegistry: PluginCardRegistry) {
    }

    static of(conversation: StoredConversation, pluginCardRegistry: PluginCardRegistry): Transcript {
        const transcript = new Transcript(pluginCardRegistry);
        transcript.read(conversation, transcript.entries, false);
        return transcript;
    }

    /** The entry a row was drawn from, wherever it stands. */
    find(id: string, among: Entry[] = this.entries): Entry | undefined {
        for (const entry of among) {
            if (entry.id === id) return entry;
            const below = entry.kind === "subAgent" ? this.find(id, entry.children) : undefined;
            if (below) return below;
        }
        return undefined;
    }

    /** Reads a session's messages into {@code target}; of a sub-agent's session only what it did, not what it said. */
    private read(conversation: StoredConversation, target: Entry[], cardsOnly: boolean): void {
        for (const stored of [...conversation.messages].sort((a, b) => a.sequence - b.sequence)) {
            const message = stored.message;
            const text = textOf(message.content);
            switch (message.type) {
                case "user":
                    if (!cardsOnly) target.push(userEntry(stored, text));
                    break;
                case "assistant":
                case "tool_call": {
                    const thought = storedThought(stored);
                    if (thought) target.push(thought);
                    if (!cardsOnly && (message.type === "assistant" || text.trim())) {
                        const cap = message.metadata["roundCap"];
                        target.push({
                            kind: "assistant", id: stored.id, text, sentAt: stored.sentAt, sequence: stored.sequence,
                            roundCap: typeof cap === "number" ? cap : undefined,
                        });
                    }
                    for (const call of message.toolCalls ?? []) this.readCall(call, conversation, target);
                    break;
                }
                case "interruption": {
                    const asking = this.tools.get(String(message.metadata["callId"] ?? ""));
                    if (asking && message.metadata["timedOut"] === true) asking.approvalTimedOut = true;
                    break;
                }
                case "tool_result":
                    this.readResult(stored, text);
                    break;
            }
        }
    }

    /** A call that started sub-agent sessions is drawn as their cards, every other call as its own. */
    private readCall(call: ToolCall, conversation: StoredConversation, target: Entry[]): void {
        const started = conversation.subAgents.filter(subAgent => subAgent.callId === call.callId);
        if (!started.length) {
            this.addTool(call, target);
            return;
        }
        for (const stored of started) {
            const subAgent: SubAgentEntry = {
                kind: "subAgent", id: `sub-${stored.sessionId}`, agentName: stored.agentName,
                subSessionId: stored.sessionId, running: stored.running, children: [],
            };
            this.read(stored.conversation, subAgent.children, true);
            const said = stored.conversation.messages.filter(message => message.message.type !== "tool_call")
                .sort((a, b) => a.sequence - b.sequence);
            subAgent.input = said.filter(message => message.message.type === "user")
                .map(message => textOf(message.message.content))[0];
            if (!stored.running) {
                subAgent.answer = said.filter(message => message.message.type === "assistant")
                    .map(message => textOf(message.message.content)).pop();
                subAgent.failed = !subAgent.answer?.trim();
            }
            this.subAgents.set(stored.sessionId, subAgent);
            target.push(subAgent);
        }
    }

    private readResult(stored: ManagedMessage, text: string): void {
        const tool = this.tools.get(String(stored.message.metadata["callId"] ?? ""));
        if (!tool) return;
        tool.running = false;
        tool.result = text;
        tool.failed = stored.message.metadata["failed"] === true || text.startsWith("Error:");
        tool.durationMillis = stored.durationMillis ?? undefined;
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
     * Takes one frame of a turn in. A replayed frame tells of something that happened before the session
     * was read: what it closes is in the store already, so it is taken away instead of kept.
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
            case "interruption_resolved": {
                const asking = this.tools.get(event.interruptionId!);
                if (asking && event.status === "timed_out") asking.approvalTimedOut = true;
                return [];
            }
            case "steered": {
                const said: SaidEntry = { kind: "user", id: event.messageId!, text: event.text ?? "", steering: true };
                this.entries.push(said);
                return [{ op: "append", entry: said }];
            }
            case "plugin_event":
                return this.pluginEvent(event, scopeKey, scope);
            case "sub_agent_started":
                return this.started(event, replayed);
            case "sub_agent_event":
                return this.tasks.has(event.taskId!) && event.event
                    ? this.apply(event.event, replayed, event.taskId) : [];
            case "sub_agent_done": {
                const subAgent = this.tasks.get(event.taskId!);
                if (!subAgent) return [];
                const closed = this.close(this.scope(event.taskId!), replayed);
                subAgent.running = false;
                subAgent.failed = event.status === "failed";
                subAgent.answer = subAgent.failed ? `Error: ${event.error ?? ""}` : event.text ?? "";
                return [...closed, { op: "update", entry: subAgent }];
            }
            default:
                return [];
        }
    }

    /**
     * A sub-agent began. The card its session was read into is the one its frames go on in; a run that
     * began before the session was read and is not in it yet stands there as its call.
     */
    private started(event: TurnEvent, replayed: boolean): Change[] {
        if (this.tasks.has(event.taskId!)) return [];
        const known = this.subAgents.get(event.subSessionId!);
        if (!known && replayed) return [];
        const subAgent: SubAgentEntry = known ?? {
            kind: "subAgent", id: `sub-${event.subSessionId}`, agentName: event.agentName ?? "sub-agent",
            subSessionId: event.subSessionId!, running: true, children: [],
        };
        this.tasks.set(event.taskId!, subAgent);
        this.scopes.set(event.taskId!, { into: subAgent });
        if (known) return [];
        this.subAgents.set(subAgent.subSessionId, subAgent);
        this.entries.push(subAgent);
        return [{ op: "append", entry: subAgent }];
    }

    /** Draws the card its extension registered for the event, or redraws the one an earlier event drew. */
    private pluginEvent(event: TurnEvent, scopeKey: string, scope: Scope): Change[] {
        const card = this.pluginCardRegistry.card(event.kind ?? "", event.details ?? {});
        if (!card) return [];
        const key = `${scopeKey}/${card.key}`;
        const drawn = this.plugins.get(key);
        if (drawn) {
            drawn.header = card.header;
            drawn.body = card.body;
            return [{ op: "update", entry: drawn }];
        }
        const entry: PluginEntry = { kind: "plugin", id: `plugin-${++pluginCards}`, header: card.header, body: card.body };
        this.plugins.set(key, entry);
        (scope.into?.children ?? this.entries).push(entry);
        return [{ op: "append", entry, into: scope.into }];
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

function textOf(content: ContentPart[]): string {
    return content.map(part => part.text ?? "").join("");
}

function userEntry(stored: ManagedMessage, text: string): Entry {
    const metadata = stored.message.metadata;
    if (metadata["insertedBy"] === "view_attachment") {
        return {
            kind: "notice", id: stored.id, label: "",
            text: `*${String(metadata["attachment"] ?? "attachment")}* shown to the assistant again`,
        };
    }
    const fromSubAgent = FROM_SUB_AGENT.exec(text);
    const names = (key: string) => (Array.isArray(metadata[key]) ? (metadata[key] as unknown[]).map(String) : undefined);
    return {
        kind: "user", id: stored.id, sentAt: stored.sentAt, sequence: stored.sequence,
        text: fromSubAgent ? text.slice(fromSubAgent[0].length) : text,
        speaker: fromSubAgent ? `↳ ${fromSubAgent[1].trim()}` : undefined,
        steering: metadata["steering"] === true,
        attached: names("attachments"), detached: names("detached"),
        media: stored.message.content.filter(part => part.kind === "image" || part.kind === "document")
            .map(part => ({ image: part.kind === "image", name: part.name ?? "", fileId: part.source?.fileId })),
    };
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
