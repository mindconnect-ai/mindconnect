import type { Api } from "../api/api";
import type { StoredConversation, StoredSubAgent } from "./transcript";

/**
 * Reads what a session stores for its conversation: its messages, and under each sub-agent call the session
 * that call started, read the same way.
 */
export class ConversationReader {

    constructor(private readonly api: Api) {
    }

    async read(sessionId: string): Promise<StoredConversation> {
        const [messages, children] = await Promise.all([this.api.messages(sessionId), this.api.children(sessionId)]);
        const subAgents = await Promise.all(children
            .filter(child => child.parentToolCallId)
            .sort((a, b) => a.createdAt.localeCompare(b.createdAt))
            .map(async (child): Promise<StoredSubAgent> => {
                const [agent, conversation] = await Promise.all([
                    this.api.sessionAgent(child.id).catch(() => null), this.read(child.id)]);
                return {
                    callId: child.parentToolCallId!, sessionId: child.id, agentName: agent?.name ?? "sub-agent",
                    running: child.turnId != null, conversation,
                };
            }));
        return { messages, subAgents };
    }
}
