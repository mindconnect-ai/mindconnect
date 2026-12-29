import type { UiAction, UiListItem, UiNode } from "@mindconnect-ai/mc-semantic-ui-core/model";
import type { Interruption } from "../api/types";
import { fenced, safe } from "./markdown";

/** The client handler an answer's button names; what is answered travels in the trigger's `url`. */
export const ANSWER_HANDLER = "chat.answer";

/** The card of a question a turn waits on: an approval with its choices, or a reply in words. */
export function interruptionCard(question: Interruption): UiListItem {
    const id = question.id;
    const parts: UiNode[] = question.kind === "tool_approval" ? approval(question) : reply(question);
    return {
        type: "item", id: cardId(id),
        label: question.kind === "tool_approval" ? "Approval required" : question.details.question ? "Question" : "Answer required",
        content: { type: "stack", id: `interruption-body-${id}`, cssClass: "interruption-request", children: parts },
    };
}

export function cardId(interruptionId: string): string {
    return `interruption-${interruptionId}`;
}

/** What a click on a card's button answers, read back from its trigger. */
export function answerOf(url: string): { interruptionId: string; approved?: boolean; remember?: "session" } {
    const query = new URLSearchParams(url);
    return {
        interruptionId: query.get("id")!,
        approved: query.has("approved") ? query.get("approved") === "true" : undefined,
        remember: query.get("remember") === "session" ? "session" : undefined,
    };
}

function approval(question: Interruption): UiNode[] {
    const id = question.id;
    const choices = [
        button(`interruption-deny-${id}`, "Reject", "DANGER", { id, approved: "false" }),
        button(`interruption-once-${id}`, "Allow once", "SECONDARY", { id, approved: "true" }),
    ];
    if (question.details.forSession !== false) {
        choices.push(button(`interruption-session-${id}`, "Allow for this session", "PRIMARY",
            { id, approved: "true", remember: "session" }));
    }
    return [
        markdown(`interruption-intro-${id}`, `The agent wants to run **\`${question.call.toolName}\`**.`),
        folded(id, "Parameters", question.details.arguments ?? question.call.arguments),
        { type: "stack", id: `interruption-choices-${id}`, direction: "HORIZONTAL", gap: 8, children: choices as unknown as UiNode[] },
    ];
}

function reply(question: Interruption): UiNode[] {
    const id = question.id;
    const formId = `interruption-reply-${id}`;
    const form: UiNode = {
        type: "form", id: formId,
        fields: [{ type: "field", id: "text", label: "Your answer", fieldType: "TEXTAREA", editable: true, required: true }],
        actions: [{ ...button(`interruption-answer-${id}`, "Answer", "PRIMARY", { id }), icon: "send",
            onClick: { behavior: "INVOKE", handler: ANSWER_HANDLER, url: new URLSearchParams({ id }).toString(), payload: formId } }],
    };
    if (question.details.question) {
        return [markdown(`interruption-intro-${id}`, `The agent asks:\n\n${safe(question.details.question)}`), form];
    }
    return [
        markdown(`interruption-intro-${id}`,
            `The agent waits for an answer to **\`${question.call.toolName}\`** (\`${question.kind}\`).`),
        folded(id, "Details", question.details),
        form,
    ];
}

function button(id: string, label: string, style: UiAction["style"], answer: Record<string, string>): UiAction {
    return {
        type: "action", id, label, style,
        onClick: { behavior: "INVOKE", handler: ANSWER_HANDLER, url: new URLSearchParams(answer).toString() },
    };
}

function folded(id: string, label: string, value: unknown): UiNode {
    return {
        type: "list", id: `interruption-params-list-${id}`,
        items: [{
            type: "item", id: `interruption-params-${id}`, label, collapseSummary: "show", collapseOpen: false,
            content: markdown(`interruption-args-${id}`, fenced(JSON.stringify(value ?? {}, null, 2), "json")),
        }],
    };
}

function markdown(id: string, content: string): UiNode {
    return { type: "markdown", id, content } as unknown as UiNode;
}
