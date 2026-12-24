import { describe, expect, it } from "vitest";
import type { ManagedMessage, TurnEvent, TurnMessage } from "../src/api/types";
import { type Change, type SubAgentEntry, type ToolEntry, Transcript } from "../src/chat/transcript";

let sequence = 0;

function stored(type: TurnMessage["type"], text: string, more: Partial<TurnMessage> = {}): ManagedMessage {
    const id = `m${++sequence}`;
    return {
        id, sequence, sentAt: "2026-01-01T10:00:00Z",
        message: { id, type, content: text ? [{ kind: "text", text }] : [], metadata: {}, ...more },
    };
}

function kinds(transcript: Transcript): string[] {
    return transcript.entries.map(entry => entry.kind);
}

function ops(changes: Change[]): string[] {
    return changes.map(change => `${change.op}:${change.entry.kind}`);
}

describe("a transcript read from stored messages", () => {

    it("pairs a tool call with its result and keeps what the model said before it", () => {
        const transcript = Transcript.of([
            stored("user", "Which files are there?"),
            stored("tool_call", "Let me look.", {
                toolCalls: [{ callId: "c1", toolName: "file_list", arguments: { path: "." } }],
                metadata: { thinking: "The user wants a listing.", thinkingMs: 1200 },
            }),
            stored("tool_result", "a.txt", { metadata: { callId: "c1", toolName: "file_list" } }),
            stored("assistant", "There is a.txt."),
        ]);

        expect(kinds(transcript)).toEqual(["user", "thinking", "assistant", "tool", "assistant"]);
        const tool = transcript.entries[3] as ToolEntry;
        expect(tool).toMatchObject({ running: false, failed: false, result: "a.txt" });
    });

    it("shows a call without a result as running and a failed one as failed", () => {
        const transcript = Transcript.of([
            stored("tool_call", "", { toolCalls: [
                { callId: "c1", toolName: "bash", arguments: {} }, { callId: "c2", toolName: "bash", arguments: {} }] }),
            stored("tool_result", "boom", { metadata: { callId: "c2", failed: true } }),
        ]);

        expect(transcript.entries).toMatchObject([{ callId: "c1", running: true }, { callId: "c2", failed: true }]);
    });

    it("names a sub-agent call after the agents it runs", () => {
        const transcript = Transcript.of([stored("tool_call", "", { toolCalls: [
            { callId: "c1", toolName: "run_agents", arguments: { tasks: [{ name: "scout" }, { name: "writer" }] } }] })]);

        expect((transcript.entries[0] as ToolEntry).toolName).toBe("↳ scout, writer");
    });
});

describe("a transcript kept up by frames", () => {

    function apply(transcript: Transcript, events: TurnEvent[], replayed = false): string[] {
        return events.flatMap(event => ops(transcript.apply(event, replayed)));
    }

    it("grows one answer from its tokens and starts another after a tool call", () => {
        const transcript = new Transcript();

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
        const transcript = Transcript.of([
            stored("tool_call", "", { toolCalls: [{ callId: "c1", toolName: "bash", arguments: {} }] })]);

        const changes = apply(transcript, [
            { type: "tool_call_started", callId: "c1", toolName: "bash", arguments: {} },
            { type: "tool_call_failed", callId: "c1", toolName: "bash", error: "no" },
        ]);

        expect(changes).toEqual(["update:tool"]);
        expect(transcript.entries).toMatchObject([{ failed: true, result: "no" }]);
    });

    it("keeps of a replayed turn only what is still being written", () => {
        const transcript = Transcript.of([
            stored("tool_call", "Let me look.", { toolCalls: [{ callId: "c1", toolName: "bash", arguments: {} }] }),
            stored("tool_result", "ok", { metadata: { callId: "c1" } }),
        ]);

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
        const transcript = new Transcript();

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
        expect(changes[1]).toMatchObject({ into: { taskId: "t1" } });
        const subAgent = transcript.entries[0] as SubAgentEntry;
        expect(subAgent).toMatchObject({ running: false, answer: "Found it.", children: [{ callId: "c9" }] });
        expect(transcript.entries).toHaveLength(1);
    });
});
