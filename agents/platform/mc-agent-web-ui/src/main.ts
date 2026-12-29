import { installDefaultHandlers, setIconSpriteUrl, SuiRenderer } from "@mindconnect-ai/mc-semantic-ui-core";
import spriteUrl from "@mindconnect-ai/mc-semantic-ui-core/icons.svg?url";
import { SuiEventBus } from "@mindconnect-ai/mc-semantic-ui-core/eventbus";
import type { UiNode } from "@mindconnect-ai/mc-semantic-ui-core/model";
import { install as installMarkdown } from "@mindconnect-ai/mc-semantic-ui-ext-markdown";
import "@mindconnect-ai/mc-semantic-ui-core/sui.css";
import "@mindconnect-ai/mc-semantic-ui-core/sui-amethyst.css";
import "../../mc-agent-chat-ui-service/src/main/resources/META-INF/resources/css/chat-ui.css";
import { Api } from "./api/api";
import { HttpClient } from "./api/http";
import { ChatView } from "./chat/chat-view";
import { PluginCardRegistry } from "./chat/plugin-card";
import { registerReviewCards } from "./chat/review-card";

// A bundler moves the icon sprite; the renderer is told where it went.
setIconSpriteUrl(spriteUrl);
const host = document.getElementById("main")!;
const renderer = installDefaultHandlers(new SuiRenderer(host));
const bus = new SuiEventBus(renderer, host);
const api = new Api(new HttpClient(() => new URLSearchParams(location.search).get("namespace")));
const pluginCards = registerReviewCards(new PluginCardRegistry());
// A script of an extension is built apart from this page: it finds the hooks of the chat here.
Object.assign(window, { mindconnect: { chat: { pluginCards } } });
let chat: ChatView | undefined;

/** The session the address names after `#`, or the list of sessions to choose one from. */
async function show(): Promise<void> {
    chat?.close();
    chat = undefined;
    const sessionId = location.hash.slice(1);
    if (!sessionId) {
        const sessions = await api.sessions();
        const list: UiNode = {
            type: "list", id: "sessions", title: "Sessions",
            items: sessions.map(session => ({
                type: "item", id: session.id, label: session.title || session.id, description: session.status,
                href: `#${session.id}`,
            })),
        };
        renderer.mount(list);
        return;
    }
    chat = new ChatView(api, bus, sessionId, pluginCards);
    renderer.mount(chat.page());
    chat.open();
}

// A link of the list changes the address only; the bus is not asked to fetch a page for it.
bus.setOnNavigate(href => {
    location.hash = href.slice(href.indexOf("#"));
});
window.addEventListener("hashchange", () => void show());
// Markdown is drawn as plain text where its library cannot be loaded; the chat opens either way.
void installMarkdown(renderer).catch(error => console.warn("markdown not loaded", error)).finally(show);
