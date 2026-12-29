/** The wire shapes of the REST API (`website/docs/agents/rest-api.md`), as far as the screens read them. */

export interface ApiList<T> {
    data: T[];
    hasMore: boolean;
}

export type SessionStatus = "idle" | "busy" | "needs_approval" | "needs_input";

export interface SessionSummary {
    id: string;
    userId: string;
    parentId?: string | null;
    /** The call of the parent that started this session as a sub-agent's. */
    parentToolCallId?: string | null;
    agentId?: string | null;
    title?: string | null;
    type: string;
    status: SessionStatus;
    createdAt: string;
    turnId?: string | null;
    turnStatus?: "queued" | "running" | "waiting" | "interrupted" | null;
    agentChangedInSession?: boolean;
}

export interface ContentPart {
    kind: "text" | "image" | "audio" | "document";
    text?: string;
    name?: string;
    source?: { kind: "url" | "file" | "inline"; fileId?: string; url?: string };
}

export interface ToolCall {
    callId: string;
    toolName: string;
    arguments: unknown;
    /** The tool behind the name the model called, where the two differ. */
    tool?: string;
}

export interface TurnMessage {
    id: string;
    turnId?: string;
    type: "user" | "assistant" | "tool_call" | "tool_dispatched" | "tool_result" | "interruption";
    content: ContentPart[];
    toolCalls?: ToolCall[];
    metadata: Record<string, unknown>;
}

export interface ManagedMessage {
    id: string;
    sequence: number;
    sentAt: string;
    message: TurnMessage;
    durationMillis?: number | null;
}

export interface Interruption {
    id: string;
    turnId: string;
    sessionId: string;
    kind: "tool_approval" | "user_input" | "custom";
    call: ToolCall;
    details: { arguments?: unknown; forSession?: boolean; question?: string };
    requestedAt?: string;
}

export interface InterruptionAnswer {
    approved?: boolean;
    remember?: "session";
    text?: string;
}

export interface ToolBinding {
    name: string;
    deferred: boolean;
    metadata: Record<string, unknown>;
}

export interface AgentDefinition {
    name: string;
    description?: string | null;
    instructions?: string | null;
    modelSettings: { model?: string | null; temperature?: number | null; maxOutputTokens?: number | null };
    tools: ToolBinding[];
    maxRounds: number;
    metadata: Record<string, unknown>;
}

export interface ManagedAgent {
    id: string;
    version: number;
    status: "draft" | "active" | "deprecated";
    group?: string | null;
    icon?: string | null;
    welcomeMessage?: string | null;
    definition: AgentDefinition;
    createdAt: string;
    updatedAt: string;
}

export type LlmConfigType = "chat" | "embedding" | "speech_to_text" | "text_to_speech";

export interface LlmConfig {
    id: string;
    name: string;
    provider?: string | null;
    model?: string | null;
    baseUrl?: string | null;
    apiKey?: string | null;
    defaultTemperature?: number | null;
    maxOutputTokens?: number | null;
    additionalParams: Record<string, unknown>;
    contextWindowTokens?: number | null;
    isAlias: boolean;
    delegatesTo?: string | null;
    retry?: { enabled: boolean; maxAttempts: number; baseBackoffMillis: number; maxBackoffMillis: number } | null;
    rateLimit?: { maxConcurrentRequests: number } | null;
    type: LlmConfigType;
    capabilities?: string[] | null;
    fallbackModels: string[];
    version: number;
}

export interface ProviderParam {
    key: string;
    label: string;
    kind: "text" | "number" | "boolean" | "select";
    options: string[];
    hint?: string | null;
    appliesTo?: string | null;
}

export interface LlmProvider {
    provider: string;
    additionalParams: ProviderParam[];
}

export interface LlmTestResult {
    ok: boolean;
    text?: string | null;
    error?: string | null;
    inputTokens?: number;
    outputTokens?: number;
    durationMillis?: number;
}

/** One event of a turn as the session stream and the turn stream frame it. */
export interface TurnEvent {
    type: string;
    text?: string;
    callId?: string;
    toolName?: string;
    arguments?: unknown;
    result?: unknown;
    error?: string;
    durationMillis?: number;
    taskId?: string;
    agentName?: string;
    subSessionId?: string;
    status?: string;
    event?: TurnEvent;
    interruption?: Interruption;
    interruptionId?: string;
    interruptions?: Interruption[];
    messageId?: string;
    liveTurnId?: string;
    firstBufferedSequence?: number;
    latestSequence?: number;
    roundCap?: number;
    sessionId?: string;
    title?: string;
    /** Of a `plugin_event`: the kind its plugin gave it, and what the plugin tells with it. */
    kind?: string;
    details?: Record<string, unknown>;
}

export interface StreamFrame {
    sequence?: number;
    turnId?: string;
    event: TurnEvent;
}

/** An entry a module or an extension adds to the side navigation; a group has children and no href. */
export interface MenuContribution {
    id: string;
    label: string;
    href?: string | null;
    icon?: string | null;
    children: MenuContribution[];
}

/** A message that waits to be taken up: said into the running turn, or for a turn of its own. */
export interface WaitingMessage {
    id: string;
    kind: "steering" | "follow_up";
    content: ContentPart[];
}

/** A file attached to a session. */
export interface AttachedFile {
    fileId?: string | null;
    name: string;
    mediaType?: string | null;
    sizeBytes: number;
}

/** What the model is given of a session, counted in tokens. */
export interface WorkingMemory {
    totalTokens: number;
    contextWindowTokens?: number | null;
}

/** A part of a message to send that is a stored file. */
export interface FilePart {
    kind: "image" | "file";
    fileId: string;
}
