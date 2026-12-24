import { describe, expect, it } from "vitest";
import { fenced, safe } from "../src/chat/markdown";

const IMG = "<img src=x onerror=alert(1)>";
const SAFE_IMG = "&lt;img src=x onerror=alert(1)>";

describe("markdown the chat did not write", () => {

    it.each([
        ["a tag outside code", 'Card: <div className="card"><Text strong>API</Text>',
            'Card: &lt;div className="card">&lt;Text strong>API&lt;/Text>'],
        ["a fenced block", 'Before <b>\n```tsx\n<div className="a" />\n```\nafter <i>',
            'Before &lt;b>\n```tsx\n<div className="a" />\n```\nafter &lt;i>'],
        ["a code span", "use `<Modal open>` here, not <Modal>", "use `<Modal open>` here, not &lt;Modal>"],
        ["a span of two backticks", "a ``code with ` and <x>`` b <y>", "a ``code with ` and <x>`` b &lt;y>"],
        ["a fence of another kind inside", "~~~~\n<a>\n```\n<b>\n~~~~\n<c>", "~~~~\n<a>\n```\n<b>\n~~~~\n&lt;c>"],
        ["an unclosed fence", "text <p>\n```html\n<div>", "text &lt;p>\n```html\n<div>"],
        ["autolinks", "see <https://example.com/a?b=1> or <mailto:x@y.z>, not <b>",
            "see <https://example.com/a?b=1> or <mailto:x@y.z>, not &lt;b>"],
        ["an escaped backtick", `\\\`${IMG}\\\``, `\\\`${SAFE_IMG}\\\``],
        ["a fence indented four spaces", `    \`\`\`\n${IMG}`, `    \`\`\`\n${SAFE_IMG}`],
        ["a fence indented three spaces", "   ```\n<b>\n   ```", "   ```\n<b>\n   ```"],
        ["a fence closed by a longer run", `\`\`\`\n<a>\n\`\`\`~\n${IMG}`, `\`\`\`\n<a>\n\`\`\`~\n${SAFE_IMG}`],
        ["a shorter run inside a fence", "````\n<a>\n```\n<b>\n````\n<c>", "````\n<a>\n```\n<b>\n````\n&lt;c>"],
        ["CRLF line ends", "```\r\n<div>\r\n```\r\n<p>", "```\r\n<div>\r\n```\r\n&lt;p>"],
        ["a span over a line break", `\`a\nb\` ${IMG} \`c\``, `\`a\nb\` ${SAFE_IMG} \`c\``],
        ["a span over a CRLF", `text \`a\r\nb\` ${IMG} \`<c>\``, `text \`a\r\nb\` ${SAFE_IMG} \`<c>\``],
        ["no span over a blank line", `\`a\n\nb ${IMG} \`c\``, `\`a\n\nb ${SAFE_IMG} \`c\``],
        ["no span out of a heading", `# \`\n\` a \` ${IMG} \``, `# \`\n\` a \` ${SAFE_IMG} \``],
        ["no span from a heading's end", `# x \`\n${IMG} \``, `# x \`\n${SAFE_IMG} \``],
        ["a span over two lines, escaped inside", "`<a\nb>`", "`&lt;a\nb>`"],
        ["a table row, cell by cell", `| a | b |\n| --- | --- |\n| \`x | \` a \` ${IMG} \` |`,
            `| a | b |\n| --- | --- |\n| \`x | \` a \` ${SAFE_IMG} \` |`],
        ["code spans in a table", "| `<b>` |\n|---|\n| `<i>` |", "| `<b>` |\n|---|\n| `<i>` |"],
        ["text without an angle bracket", "**bold** and `code` > quote", "**bold** and `code` > quote"],
    ])("keeps tags out of %s", (_what, markdown, expected) => {
        expect(safe(markdown)).toBe(expected);
    });

    it("fences text in more backticks than it holds", () => {
        expect(fenced("# README\n```\n<div>\n```\n")).toBe("````\n# README\n```\n<div>\n```\n````");
    });
});
