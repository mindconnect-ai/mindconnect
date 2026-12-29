import { ApiError, HttpClient } from "./http";
import { FrameStream, type FrameStreamListener } from "./sse";
import type {
    AgentDefinition, ApiList, AttachedFile, FilePart, Interruption, InterruptionAnswer, LlmConfig, LlmProvider,
    LlmTestResult, ManagedAgent, ManagedMessage, MenuContribution, SessionSummary, WaitingMessage, WorkingMemory,
} from "./types";

/** The four calls every stored entity answers; what a generic list, detail and form work against. */
export interface EntityApi<T> {
    list(): Promise<T[]>;
    get(id: string): Promise<T>;
    create(body: unknown): Promise<T>;
    change(id: string, mergePatch: unknown): Promise<T>;
    remove(id: string): Promise<void>;
}

function entityApi<T>(http: HttpClient, path: string): EntityApi<T> {
    return {
        list: async () => (await http.get<ApiList<T>>(path)).data,
        get: id => http.get<T>(`${path}/${encodeURIComponent(id)}`),
        create: body => http.post<T>(path, body),
        change: (id, mergePatch) => http.patch<T>(`${path}/${encodeURIComponent(id)}`, mergePatch),
        remove: id => http.delete(`${path}/${encodeURIComponent(id)}`),
    };
}

/** The server as the screens call it: one method per request, no screen knows a path. */
export class Api {

    readonly agents: EntityApi<ManagedAgent> & { copy(id: string): Promise<ManagedAgent> };
    readonly llmConfigs: EntityApi<LlmConfig> & {
        providers(): Promise<LlmProvider[]>;
        test(id: string, message: string): Promise<LlmTestResult>;
    };

    constructor(private readonly http: HttpClient) {
        this.agents = {
            ...entityApi<ManagedAgent>(http, "/api/agents"),
            copy: id => http.post<ManagedAgent>(`/api/agents/${id}/copy`),
        };
        this.llmConfigs = {
            ...entityApi<LlmConfig>(http, "/api/llm-configs"),
            // Before 0.10 the providers came as a bare array; both spellings are read.
            providers: async () => {
                const answer = await http.get<LlmProvider[] | ApiList<LlmProvider>>("/api/llm-configs/providers");
                return Array.isArray(answer) ? answer : answer.data;
            },
            test: (id, message) => http.post<LlmTestResult>(`/api/llm-configs/${id}/test`, { message }),
        };
    }

    async sessions(agentId?: string): Promise<SessionSummary[]> {
        const query = agentId ? `?agentId=${encodeURIComponent(agentId)}` : "";
        return (await this.http.get<ApiList<SessionSummary>>(`/api/sessions${query}`)).data;
    }

    session(id: string): Promise<SessionSummary> {
        return this.http.get(`/api/sessions/${id}`);
    }

    startSession(agentId: string): Promise<SessionSummary> {
        return this.http.post("/api/sessions", { agentId });
    }

    renameSession(id: string, title: string): Promise<SessionSummary> {
        return this.http.patch(`/api/sessions/${id}`, { title });
    }

    deleteSession(id: string): Promise<void> {
        return this.http.delete(`/api/sessions/${id}`);
    }

    forkSession(id: string): Promise<SessionSummary> {
        return this.http.post(`/api/sessions/${id}/fork`);
    }

    async messages(sessionId: string): Promise<ManagedMessage[]> {
        return (await this.http.get<ApiList<ManagedMessage>>(`/api/sessions/${sessionId}/messages`)).data;
    }

    /** Drops the messages from `fromSequence` on; the API counts sequences in 32 bits. */
    deleteMessagesFrom(sessionId: string, fromSequence: number): Promise<void> {
        return this.http.delete(
            `/api/sessions/${sessionId}/messages?fromSequence=${fromSequence}&toSequence=${2 ** 31 - 1}`);
    }

    async children(sessionId: string): Promise<SessionSummary[]> {
        return (await this.http.get<ApiList<SessionSummary>>(`/api/sessions/${sessionId}/children`)).data;
    }

    /** The agent a session runs: its own copy of the definition. */
    sessionAgent(sessionId: string): Promise<AgentDefinition> {
        return this.http.get(`/api/sessions/${sessionId}/agent`);
    }

    workingMemory(sessionId: string): Promise<WorkingMemory> {
        return this.http.get(`/api/sessions/${sessionId}/working-memory`);
    }

    async waitingMessages(sessionId: string): Promise<WaitingMessage[]> {
        return (await this.http.get<ApiList<WaitingMessage>>(`/api/sessions/${sessionId}/waiting-messages`)).data;
    }

    withdrawWaitingMessage(sessionId: string, messageId: string): Promise<void> {
        return this.http.delete(`/api/sessions/${sessionId}/waiting-messages/${encodeURIComponent(messageId)}`);
    }

    async attachments(sessionId: string): Promise<AttachedFile[]> {
        return (await this.http.get<ApiList<AttachedFile>>(`/api/sessions/${sessionId}/attachments`)).data;
    }

    attach(sessionId: string, file: File): Promise<unknown> {
        return this.http.upload(`/api/sessions/${sessionId}/attachments`, file);
    }

    detach(sessionId: string, name: string): Promise<void> {
        return this.http.delete(`/api/sessions/${sessionId}/attachments/${encodeURIComponent(name)}`);
    }

    async interruptions(sessionId: string): Promise<Interruption[]> {
        return (await this.http.get<ApiList<Interruption>>(`/api/sessions/${sessionId}/interruptions`)).data;
    }

    answerInterruption(sessionId: string, interruptionId: string, answer: InterruptionAnswer): Promise<unknown> {
        return this.http.post(`/api/sessions/${sessionId}/interruptions/${encodeURIComponent(interruptionId)}/answer`, answer);
    }

    /**
     * Submits a message. The answer is the turn's own event stream, which is not read: the
     * session stream carries the same frames and goes on after an interruption.
     */
    async sendMessage(sessionId: string, message: string, parts: FilePart[] = []): Promise<void> {
        const response = await this.http.open("POST", `/api/sessions/${sessionId}/chat`,
            parts.length ? { message, parts } : { message });
        void response.body?.cancel();
    }

    steer(sessionId: string, message: string): Promise<void> {
        return this.http.post(`/api/sessions/${sessionId}/steer`, { message });
    }

    cancelTurn(sessionId: string): Promise<void> {
        return this.http.post(`/api/sessions/${sessionId}/cancel`);
    }

    /**
     * The session's stream, always from the start of its buffer: a client reads the messages after each
     * `attached` frame and draws a running turn from what is replayed, the same way on every attach.
     */
    sessionStream(sessionId: string, listener: FrameStreamListener): FrameStream {
        return new FrameStream(this.http, () => `/api/sessions/${sessionId}/stream?lastSequence=0&deltas=true`, listener);
    }

    userStream(listener: FrameStreamListener): FrameStream {
        return new FrameStream(this.http, () => "/api/users/me/stream", listener);
    }

    /** What modules and extensions add to the navigation; none where the server has no such endpoint. */
    async menuContributions(): Promise<MenuContribution[]> {
        try {
            return await this.http.get<MenuContribution[]>("/admin/menu-contributions");
        } catch (error) {
            if (error instanceof ApiError && error.status === 404) return [];
            throw error;
        }
    }
}
