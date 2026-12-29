import type { StreamFrame } from "./types";
import type { HttpClient } from "./http";

/** Cuts the text of an event stream into its `data:` payloads; comments and other fields are skipped. */
export class SseParser {

    private buffer = "";

    push(chunk: string): string[] {
        this.buffer += chunk;
        const events = this.buffer.split(/\r?\n\r?\n/);
        this.buffer = events.pop() ?? "";
        return events
            .map(event => event.split(/\r?\n/)
                .filter(line => line.startsWith("data:"))
                .map(line => line.slice(5).replace(/^ /, ""))
                .join("\n"))
            .filter(data => data.length > 0);
    }
}

export interface FrameStreamListener {
    frame(frame: StreamFrame): void;
    /** The connection came back after it was lost; whatever is not replayed has to be read again. */
    reconnected?(): void;
}

/**
 * A stream of frames that stays open: read with `fetch` (an `EventSource` sends no namespace
 * header), reconnected after a break with the last sequence seen so the server replays the rest.
 */
export class FrameStream {

    private readonly abort = new AbortController();
    private lastSequence = 0;
    private attempts = 0;

    constructor(private readonly http: HttpClient, private readonly path: (lastSequence: number) => string,
                private readonly listener: FrameStreamListener) {
        void this.run();
    }

    close(): void {
        this.abort.abort();
    }

    private async run(): Promise<void> {
        while (!this.abort.signal.aborted) {
            try {
                const response = await this.http.open("GET", this.path(this.lastSequence), undefined, this.abort.signal);
                if (this.attempts > 0) this.listener.reconnected?.();
                this.attempts = 0;
                await this.read(response);
            } catch (error) {
                if (this.abort.signal.aborted) return;
                console.warn("stream lost, reconnecting", error);
            }
            this.attempts++;
            await pause(Math.min(1000 * this.attempts, 10_000));
        }
    }

    private async read(response: Response): Promise<void> {
        const reader = response.body!.pipeThrough(new TextDecoderStream()).getReader();
        const parser = new SseParser();
        for (;;) {
            const { value, done } = await reader.read();
            if (done) return;
            for (const data of parser.push(value)) {
                const frame = JSON.parse(data) as StreamFrame;
                if (frame.sequence !== undefined) this.lastSequence = frame.sequence;
                this.listener.frame(frame);
            }
        }
    }
}

function pause(millis: number): Promise<void> {
    return new Promise(resolve => setTimeout(resolve, millis));
}
