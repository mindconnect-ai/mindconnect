import { PluginCardRegistry } from "../src/chat/plugin-card";
import { registerReviewCards } from "../src/chat/review-card";
import { describe, expect, it } from "vitest";
import type { ManagedMessage, TurnEvent, TurnMessage } from "../src/api/types";
import {
    type Change, type StoredConversation, type StoredSubAgent, type SubAgentEntry, type ToolEntry, Transcript,
} from "../src/chat/transcript";

let sequence = 0;

function stored(type: TurnMessage["type"], text: string, more: Partial<TurnMessage> = {}): ManagedMessage {
    const id = `m${++sequence}`;
    return {
        id, sequence, sentAt: "2026-01-01T10:00:00Z",
        message: { id, type, content: text ? [{ kind: "text", text }] : [], metadata: {}, ...more },
    };
}

const CARDS = registerReviewCards(new PluginCardRegistry());

function conversation(messages: ManagedMessage[], subAgents: StoredSubAgent[] = []): StoredConversation {
    return { messages, subAgents };
}

function kinds(transcript: Transcript): string[] {
    return transcript.entries.map(entry => entry.kind);
}

function ops(changes: Change[]): string[] {
    return changes.map(change => `${change.op}:${change.entry.kind}`);
}

describe("a transcript read from stored messages", () => {

    it("pairs a tool call with its result and keeps what the model said before it", () => {
        const transcript = Transcript.of(conversation([
            stored("user", "Which files are there?"),
            stored("tool_call", "Let me look.", {
                toolCalls: [{ callId: "c1", toolName: "file_list", arguments: { path: "." } }],
                metadata: { thinking: "The user wants a listing.", thinkingMs: 1200 },
            }),
            stored("tool_result", "a.txt", { metadata: { callId: "c1", toolName: "file_list" } }),
            stored("assistant", "There is a.txt."),
        ]), CARDS);

        expect(kinds(transcript)).toEqual(["user", "thinking", "assistant", "tool", "assistant"]);
        const tool = transcript.entries[3] as ToolEntry;
        expect(tool).toMatchObject({ running: false, failed: false, result: "a.txt" });
    });

    it("shows a call without a result as running and a failed one as failed", () => {
        const transcript = Transcript.of(conversation([
            stored("tool_call", "", { toolCalls: [
                { callId: "c1", toolName: "bash", arguments: {} }, { callId: "c2", toolName: "bash", arguments: {} }] }),
            stored("tool_result", "boom", { metadata: { callId: "c2", failed: true } }),
        ]), CARDS);

        expect(transcript.entries).toMatchObject([{ callId: "c1", running: true }, { callId: "c2", failed: true }]);
    });

    it("names a sub-agent call after the agents it runs", () => {
        const transcript = Transcript.of(conversation([stored("tool_call", "", { toolCalls: [
            { callId: "c1", toolName: "run_agents", arguments: { tasks: [{ name: "scout" }, { name: "writer" }] } }] })]), CARDS);

        expect((transcript.entries[0] as ToolEntry).toolName).toBe("↳ scout, writer");
    });
});

describe("a transcript of a session whose calls started sub-agents", () => {

    const child: StoredSubAgent = {
        callId: "c1", sessionId: "s2", agentName: "scout", running: false,
        conversation: conversation([
            stored("user", "What time is it?"),
            stored("tool_call", "", { toolCalls: [{ callId: "c9", toolName: "clock", arguments: {} }] }),
            stored("tool_result", "noon", { metadata: { callId: "c9" } }),
            stored("assistant", "It is noon."),
        ]),
    };
    const delegating = stored("tool_call", "", {
        toolCalls: [{ callId: "c1", toolName: "run_agent", arguments: { name: "scout" } }] });

    it("draws the session a call started as its card, with what the sub-agent did and answered", () => {
        const transcript = Transcript.of(conversation(
            [delegating, stored("tool_result", "It is noon.", { metadata: { callId: "c1" } })], [child]), CARDS);

        expect(transcript.entries).toMatchObject([{
            kind: "subAgent", agentName: "scout", subSessionId: "s2", running: false, failed: false,
            input: "What time is it?", answer: "It is noon.", children: [{ kind: "tool", callId: "c9", result: "noon" }],
        }]);
        expect(transcript.find("tool-c9")).toMatchObject({ toolName: "clock" });
    });

    it("goes on in that card when the sub-agent's frames are replayed", () => {
        const transcript = Transcript.of(conversation([delegating], [{ ...child, running: true }]), CARDS);

        const changes = [
            { type: "sub_agent_started", taskId: "t1", agentName: "scout", subSessionId: "s2" },
            { type: "sub_agent_event", taskId: "t1",
                event: { type: "tool_call_started", callId: "c9", toolName: "clock", arguments: {} } },
            { type: "sub_agent_event", taskId: "t1",
                event: { type: "tool_call_started", callId: "c10", toolName: "clock", arguments: {} } },
            { type: "sub_agent_done", taskId: "t1", status: "completed", text: "Noon." },
        ].flatMap(event => transcript.apply(event, true));

        expect(ops(changes)).toEqual(["append:tool", "update:subAgent"]);
        expect(transcript.entries).toHaveLength(1);
        expect(transcript.entries[0]).toMatchObject({ running: false, answer: "Noon.", children: [{}, { callId: "c10" }] });
    });
});

describe("what a stored message says beside its text", () => {

    it("names the files sent and announced with a user's message", () => {
        const transcript = Transcript.of(conversation([stored("user", "Look.", {
            content: [{ kind: "text", text: "Look." }, { kind: "image", name: "cat.png", source: { kind: "file", fileId: "file-1" } }],
            metadata: { attachments: ["notes.pdf"], steering: true },
        })]), CARDS);

        expect(transcript.entries[0]).toMatchObject({
            text: "Look.", steering: true, attached: ["notes.pdf"], media: [{ image: true, name: "cat.png", fileId: "file-1" }],
        });
    });

    it("shows a sub-agent that reported back as the speaker", () => {
        const transcript = Transcript.of(conversation([stored("user", "[sub-agent session scout-1]\n\nDone.")]), CARDS);

        expect(transcript.entries[0]).toMatchObject({ speaker: "↳ scout-1", text: "Done." });
    });

    it("marks the call whose approval nobody answered", () => {
        const transcript = Transcript.of(conversation([
            stored("tool_call", "", { toolCalls: [{ callId: "c1", toolName: "bash", arguments: {} }] }),
            stored("interruption", "", { metadata: { callId: "c1", timedOut: true } }),
            stored("tool_result", "The user did not approve this call.", { metadata: { callId: "c1", failed: true } }),
        ]), CARDS);

        expect(transcript.entries[0]).toMatchObject({ failed: true, approvalTimedOut: true });
    });
});

describe("a transcript kept up by frames", () => {

    function apply(transcript: Transcript, events: TurnEvent[], replayed = false): string[] {
        return events.flatMap(event => ops(transcript.apply(event, replayed)));
    }

    it("grows one answer from its tokens and starts another after a tool call", () => {
        const transcript = new Transcript(CARDS);

        const changes = apply(transcript, [
            { type: "thinking", text: "Hm" }, { type: "thinking", text: "m." },
            { type: "token", text: "Let me " }, { type: "token", text: "look." },
            { type: "tool_call_started", callId: "c1", toolName: "bash", arguments: {} },
            { type: "tool_call_result", callId: "c1", toolName: "bash", result: "ok", durationMillis: 12 },
            { type: "token", text: "Done." },
        ]);

        expect(changes).toEqual(["append:thinking", "update:thinking", "update:thinking", "append:assistant",
            "update:assistant", "append:tool", "update:tool", "append:assistant"]);
        expect(transcript.entries).toMatchObject([
            { kind: "thinking", text: "Hmm.", running: false }, { kind: "assistant", text: "Let me look." },
            { kind: "tool", result: "ok", running: false, durationMillis: 12 }, { kind: "assistant", text: "Done." },
        ]);
    });

    it("finishes the card the stored messages left running instead of adding a second one", () => {
        const transcript = Transcript.of(conversation([
            stored("tool_call", "", { toolCalls: [{ callId: "c1", toolName: "bash", arguments: {} }] })]), CARDS);

        const changes = apply(transcript, [
            { type: "tool_call_started", callId: "c1", toolName: "bash", arguments: {} },
            { type: "tool_call_failed", callId: "c1", toolName: "bash", error: "no" },
        ]);

        expect(changes).toEqual(["update:tool"]);
        expect(transcript.entries).toMatchObject([{ failed: true, result: "no" }]);
    });

    it("keeps of a replayed turn only what is still being written", () => {
        const transcript = Transcript.of(conversation([
            stored("tool_call", "Let me look.", { toolCalls: [{ callId: "c1", toolName: "bash", arguments: {} }] }),
            stored("tool_result", "ok", { metadata: { callId: "c1" } }),
        ]), CARDS);

        apply(transcript, [
            { type: "token", text: "Let me look." },
            { type: "tool_call_started", callId: "c1", toolName: "bash", arguments: {} },
            { type: "tool_call_result", callId: "c1", toolName: "bash", result: "ok" },
            { type: "token", text: "So far" },
        ], true);

        expect(transcript.entries).toMatchObject([
            { kind: "assistant", text: "Let me look." }, { kind: "tool", result: "ok" },
            { kind: "assistant", text: "So far" },
        ]);
    });

    it("draws a sub-agent's calls into its card and ends it with its answer", () => {
        const transcript = new Transcript(CARDS);

        const changes = [
            { type: "tool_call_started", callId: "c1", toolName: "run_agent", arguments: { name: "scout" } },
            { type: "sub_agent_started", taskId: "t1", agentName: "scout", subSessionId: "s2" },
            { type: "sub_agent_event", taskId: "t1", event: { type: "token", text: "not shown" } },
            { type: "sub_agent_event", taskId: "t1",
                event: { type: "tool_call_started", callId: "c9", toolName: "bash", arguments: {} } },
            { type: "sub_agent_done", taskId: "t1", status: "completed", text: "Found it." },
            { type: "tool_call_result", callId: "c1", toolName: "run_agent", result: "Found it." },
        ].flatMap(event => transcript.apply(event));

        expect(ops(changes)).toEqual(["append:subAgent", "append:tool", "update:subAgent"]);
        expect(changes[1]).toMatchObject({ into: { subSessionId: "s2" } });
        const subAgent = transcript.entries[0] as SubAgentEntry;
        expect(subAgent).toMatchObject({ running: false, answer: "Found it.", children: [{ callId: "c9" }] });
        expect(transcript.entries).toHaveLength(1);
    });
});

describe("an event a plugin defines", () => {

    it("draws the card its extension registered, and a later event of the same card redraws it", () => {
        const transcript = new Transcript(CARDS);

        const changes = [
            { type: "plugin_event", kind: "review.started", details: { reviewer: "critic" } },
            { type: "plugin_event", kind: "review.finished", details: { reviewer: "critic", verdict: "MODIFIED" } },
        ].flatMap(event => transcript.apply(event));

        expect(ops(changes)).toEqual(["append:plugin", "update:plugin"]);
        expect(transcript.entries).toMatchObject([{ kind: "plugin", header: "✎ critic  (modified)" }]);
    });

    it("is passed by when nobody registered a card for its kind", () => {
        const transcript = new Transcript(CARDS);

        expect(transcript.apply({ type: "plugin_event", kind: "skill.loaded", details: { skill: "pdf" } })).toEqual([]);
        expect(transcript.entries).toEqual([]);
    });
});
