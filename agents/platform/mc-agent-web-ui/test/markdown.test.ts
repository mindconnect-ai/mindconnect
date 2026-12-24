import { describe, expect, it } from "vitest";
import { fenced, safe } from "../src/chat/markdown";

describe("markdown the chat did not write", () => {

    it("cannot open a tag outside code", () => {
        expect(safe("Hi <img src=x onerror=alert(1)> and `<b>`")).toBe("Hi &lt;img src=x onerror=alert(1)> and `<b>`");
    });

    it("keeps a fenced block as it is", () => {
        const text = "before <a>\n```html\n<script>\n```\nafter <b>";
        expect(safe(text)).toBe("before &lt;a>\n```html\n<script>\n```\nafter &lt;b>");
    });

    it("fences text in more backticks than it holds", () => {
        expect(fenced("a ``` b")).toBe("````\na ``` b\n````");
    });
});
