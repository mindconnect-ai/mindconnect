/**
 * Markdown the chat did not write itself, made safe for the renderer, which passes raw HTML through: every
 * `<` outside code becomes `&lt;`. Code keeps it, since the renderer escapes code on its own.
 */
export function safe(markdown: string): string {
    if (!markdown.includes("<")) return markdown;
    let fence: string | null = null;
    return markdown.split("\n").map(line => {
        const opened = /^ {0,3}(`{3,}|~{3,})/.exec(line);
        if (fence) {
            if (opened && opened[1].startsWith(fence)) fence = null;
            return line;
        }
        if (opened) {
            fence = opened[1];
            return line;
        }
        // Odd parts lie between a pair of backtick runs on this line: a code span.
        return line.split(/(`+[^`\n]*`+)/).map((part, i) => (i % 2 ? part : part.replaceAll("<", "&lt;"))).join("");
    }).join("\n");
}

/** The text as a code block, in a fence longer than any run of backticks in it. */
export function fenced(text: string, info = ""): string {
    const longest = Math.max(0, ...(text.match(/`+/g) ?? []).map(run => run.length));
    return `${"`".repeat(Math.max(3, longest + 1))}${info}\n${text}${text.endsWith("\n") ? "" : "\n"}${"`".repeat(Math.max(3, longest + 1))}`;
}
