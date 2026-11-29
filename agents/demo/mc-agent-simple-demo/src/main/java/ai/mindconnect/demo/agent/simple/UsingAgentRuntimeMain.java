package ai.mindconnect.demo.agent.simple;

import java.util.Map;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;


/**
 * The smallest agent runtime there is, embedded in a plain Java program — no
 * Spring, no tools. {@link DemoRuntime#build} assembles it from plugins, the
 * way a server does. We load one LLM config and one agent from the
 * classpath, ask a question, and print the answer. See
 * {@link AgentDelegationMain} for tools and sub-agents.
 *
 * <p>Needs a running OpenAI-compatible endpoint matching
 * {@code demo-llm-config.json} (defaults to LM Studio on
 * {@code http://localhost:1234} — adjust model/baseUrl there).
 */
public class UsingAgentRuntimeMain {

    public static void main(String[] args) {
        PluginRegistry registry = new DefaultPluginRegistry();
        try (SessionRuntime runtime = DemoRuntime.build(registry, Map.of())) {
            DemoRuntime.llmConfigFromClasspath(registry, "demo-llm-config.json");
            DemoRuntime.agentFromClasspath(registry, "demo-agent.json");

            String question = args.length > 0 ? String.join(" ", args)
                    : "In one sentence: what is a vector store?";
            System.out.println("Q: " + question);

            String answer = DemoRuntime.ask(registry, "demo-agent", "demo-user", question, event -> { });
            System.out.println("A: " + answer);
        }
    }
}
