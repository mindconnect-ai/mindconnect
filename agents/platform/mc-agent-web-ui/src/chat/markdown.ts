/**
 * Markdown the chat did not write itself — an agent's answer, its thoughts, a tool's output, what the user
 * typed — made safe for the renderer, which passes raw HTML through: every `<` that could open a tag outside
 * code becomes `&lt;`. It reads blocks and code spans the way the renderer does, since a stretch taken for
 * code that the renderer draws as markdown would let a tag through.
 */

const FENCE_OPEN = /^ {0,3}(`{3,}|~{3,})(.*)$/;
const BLOCK_START = /^ {0,3}(#{1,6}(\s|$)|>|[-+*](\s|$)|\d{1,9}[.)](\s|$))/;
const WHOLE_LINE_BLOCK = /^ {0,3}(#{1,6}(\s.*)?|([-*_])( *\3){2,} *|=+ *|-+ *)$/;
const TABLE_DELIMITER = /^ {0,3}\|?( *:?-+:? *\|)* *:?-+:? *\|? *$/;
const AUTOLINK = /<(?:https?:\/\/|mailto:)[^\s<>]*>/y;

export function safe(markdown: string): string {
    if (!markdown.includes("<")) return markdown;
    const out: string[] = [];
    let paragraph = "";
    let table = false;
    let closing: RegExp | null = null;
    const flush = () => {
        if (paragraph) out.push(escapeInline(paragraph));
        paragraph = "";
    };
    const lines = markdown.split("\n");
    lines.forEach((text, index) => {
        const line = index < lines.length - 1 ? `${text}\n` : text;
        const bare = text.endsWith("\r") ? text.slice(0, -1) : text;
        if (closing) {
            out.push(line);
            if (closing.test(bare)) closing = null;
            return;
        }
        const fence = FENCE_OPEN.exec(bare);
        if (fence && !(fence[1].startsWith("`") && fence[2].includes("`"))) {
            flush();
            table = false;
            closing = new RegExp(`^ {0,3}${fence[1]}[~\`]* *$`);
            out.push(line);
        } else if (table && bare.trim() && !BLOCK_START.test(bare)) {
            out.push(escapeCells(line));
        } else if (paragraph && bare.includes("|") && TABLE_DELIMITER.test(bare)) {
            // The line before a delimiter row is the table's header, not the end of a paragraph.
            const from = paragraph.lastIndexOf("\n", paragraph.length - 2) + 1;
            const header = paragraph.slice(from);
            paragraph = paragraph.slice(0, from);
            flush();
            table = true;
            out.push(escapeCells(header), escapeCells(line));
        } else {
            table = false;
            if (!bare.trim() || BLOCK_START.test(bare)) flush();
            paragraph += line;
            if (!bare.trim() || WHOLE_LINE_BLOCK.test(bare)) flush();
        }
    });
    flush();
    return out.join("");
}

/** The text as a code block, in a fence longer than any run of backticks in it. */
export function fenced(text: string, info = ""): string {
    const longest = Math.max(0, ...(text.match(/`+/g) ?? []).map(run => run.length));
    const fence = "`".repeat(Math.max(3, longest + 1));
    return `${fence}${info}\n${text}${text.endsWith("\n") ? "" : "\n"}${fence}`;
}

/** A table splits a row into cells before it looks for code spans, so a span never pairs across cells. */
function escapeCells(row: string): string {
    let out = "";
    let cell = 0;
    for (let i = 0; i < row.length; i++) {
        if (row[i] === "|" && (i === 0 || row[i - 1] !== "\\")) {
            out += `${escapeInline(row.slice(cell, i))}|`;
            cell = i + 1;
        }
    }
    return out + escapeInline(row.slice(cell));
}

function escapeInline(text: string): string {
    let out = "";
    let i = 0;
    while (i < text.length) {
        const c = text[i];
        if (c === "\\" && text[i + 1] === "`") {
            out += text.slice(i, i + 2);
            i += 2;
        } else if (c === "`") {
            const runEnd = endOfRun(text, i);
            const close = closingRun(text, runEnd, runEnd - i);
            if (close < 0) {
                out += text.slice(i, runEnd);
                i = runEnd;
            } else {
                const span = text.slice(i, close);
                out += uncertain(span) ? span.replaceAll("<", "&lt;") : span;
                i = close;
            }
        } else if (c === "<") {
            AUTOLINK.lastIndex = i;
            const link = AUTOLINK.exec(text);
            out += link ? link[0] : "&lt;";
            i += link ? link[0].length : 1;
        } else {
            out += c;
            i++;
        }
    }
    return out;
}

/** A span the renderer may read otherwise: over a line break, or with a cell's border in it. */
function uncertain(span: string): boolean {
    return span.includes("\n") || /(^|[^\\])\|/.test(span);
}

function endOfRun(text: string, from: number): number {
    let end = from;
    while (text[end] === "`") end++;
    return end;
}

/** Where the run of backticks of the same length ends that closes a span opened before `from`; -1 for none. */
function closingRun(text: string, from: number, length: number): number {
    let i = from;
    while (i < text.length) {
        if (text[i] !== "`") {
            i++;
            continue;
        }
        const runEnd = endOfRun(text, i);
        if (runEnd - i === length) return runEnd;
        i = runEnd;
    }
    return -1;
}
