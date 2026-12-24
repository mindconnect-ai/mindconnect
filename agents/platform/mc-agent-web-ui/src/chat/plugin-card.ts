/**
 * What an event a plugin defines shows in the conversation: a card that folds, like a tool call's. Events
 * that name the same `key` tell of the same card, so a later one redraws what an earlier one drew.
 */
export interface PluginCard {
    key: string;
    header: string;
    /** Markdown the card unfolds to; it is drawn as given, so whoever writes it escapes what it did not write. */
    body?: string;
}

/** Makes the card of one event from the details its plugin gave it. */
export type PluginCardFactory = (details: Record<string, unknown>) => PluginCard;

/**
 * The cards extensions contribute for their plugins' events, by the kind of event. An event of a kind
 * nobody registered is not shown.
 */
export class PluginCardRegistry {

    private readonly factories = new Map<string, PluginCardFactory>();

    register(kind: string, factory: PluginCardFactory): this {
        this.factories.set(kind, factory);
        return this;
    }

    card(kind: string, details: Record<string, unknown>): PluginCard | undefined {
        return this.factories.get(kind)?.(details);
    }
}
