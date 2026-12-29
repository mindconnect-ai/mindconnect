import { describe, expect, it } from "vitest";
import { DOWNLOAD_HANDLER, EntryRenderer, SHOWN_OUTPUT_CHARS } from "../src/chat/entry-node";
import type { ToolEntry } from "../src/chat/transcript";

const renderer = new EntryRenderer("helper");
const json = (node: unknown) => JSON.stringify(node);

function tool(fields: Partial<ToolEntry>): ToolEntry {
    return { kind: "tool", id: "tool-c1", callId: "c1", toolName: "bash", arguments: {}, running: false, ...fields };
}

describe("a row of the conversation", () => {

    it("offers to answer a stored message of the user again and to drop it, a message still on its way neither", () => {
        const stored = renderer.item({ kind: "user", id: "m1", text: "Hi", sequence: 3 });
        const typed = renderer.item({ kind: "user", id: "m2", text: "Hi" });

        expect(stored.actions?.map(action => action.onClick?.handler)).toEqual(["chat.regenerate", "chat.delete"]);
        expect(stored.actions?.every(action => action.onClick?.url === "3")).toBe(true);
        expect(typed.actions).toEqual([]);
    });

    it("keeps a tag out of the bubble, whether it came in the text or in a file's name", () => {
        const row = renderer.item({
            kind: "user", id: "m1", text: "look at <div>", attached: ["a<b>[x](y).png"], steering: true,
            media: [{ image: true, name: "cat.png", fileId: "f 1" }],
        });

        const content = (row.content as unknown as { content: string }).content;
        expect(content).toContain("📎 *a&lt;b>xy.png*");
        expect(content).toContain("look at &lt;div>");
        expect(content).toContain("[![cat.png](/api/files/f%201/content)](/api/files/f%201/content)");
        expect(content).toContain("sent during the turn");
    });

    it("says of a call that it was not approved, or that nobody answered", () => {
        const refused = tool({ failed: true, result: "The user did not approve this call." });

        expect(renderer.item(refused).collapseSummary).toBe("⊘ bash  (not approved)");
        expect(renderer.item({ ...refused, approvalTimedOut: true }).collapseSummary).toBe("⊘ bash  (approval timed out)");
        expect(renderer.item(tool({ failed: true, result: "Error: boom", durationMillis: 4 })).collapseSummary)
            .toBe("✗ bash  (4 ms)");
    });

    it("shows the beginning of a long result and offers the whole of it", () => {
        const long = renderer.item(tool({ result: "x".repeat(SHOWN_OUTPUT_CHARS + 25) }));
        const short = renderer.item(tool({ result: "ok" }));

        expect(json(long.content)).toContain("… 25 more characters.");
        expect(json(long.content)).toContain(DOWNLOAD_HANDLER);
        expect(json(short.content)).not.toContain(DOWNLOAD_HANDLER);
    });

    it("notes the round cap an answer was given at", () => {
        const row = renderer.item({ kind: "assistant", id: "m1", text: "Done.", roundCap: 12 });

        expect(json(row.content)).toContain("round cap of 12 tool rounds");
    });
});
