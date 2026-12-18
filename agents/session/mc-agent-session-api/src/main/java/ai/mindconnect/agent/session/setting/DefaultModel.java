package ai.mindconnect.agent.session.setting;

/**
 * The LLM config an agent is given when whoever creates it — a form, a REST call, a workflow step —
 * names none: the runtime's default model, the one its builder's {@code defaultModel} names, else the
 * first config it was given. In the plugin registry only where there is one.
 *
 * @param configName the name of the config, as an agent's model names it
 */
public record DefaultModel(String configName) {
}
