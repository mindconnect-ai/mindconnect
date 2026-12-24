import type { PluginCardRegistry } from "./plugin-card";

const MARKS: Record<string, string> = { PASSED: "✓", MODIFIED: "✎", BLOCKED: "✗" };

/** The cards of the reviewers that read an agent's answer before it is given: one per reviewer, with its verdict. */
export function registerReviewCards(registry: PluginCardRegistry): PluginCardRegistry {
    const key = (details: Record<string, unknown>) => `review-${String(details["reviewer"])}`;
    return registry
        .register("review.started", details => ({
            key: key(details), header: `⧖ ${String(details["reviewer"])} — reviewing…`,
        }))
        .register("review.finished", details => {
            const verdict = String(details["verdict"] ?? "");
            return {
                key: key(details),
                header: `${MARKS[verdict] ?? "•"} ${String(details["reviewer"])}  (${verdict.toLowerCase()})`,
            };
        });
}
