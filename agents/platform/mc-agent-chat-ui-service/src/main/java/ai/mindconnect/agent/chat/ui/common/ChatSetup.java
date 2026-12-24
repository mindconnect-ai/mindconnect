package ai.mindconnect.agent.chat.ui.common;

import ai.mindconnect.agent.chat.ui.command.ChatCommandCatalog;
import ai.mindconnect.agent.chat.ui.component.ModelLabel;
import ai.mindconnect.agent.ui.shared.ChatHost;
import ai.mindconnect.agent.ui.shared.ConnectionChipComponent;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.port.in.LlmConfigService;

/** Chat UI: what the host sets the chat up with, from its models and voice to the tools and commands it offers. */
public record ChatSetup(LlmConfigService llmConfigService, EnvVarResolver environment, String voicePath,
                        ChatRuntime runtime, ChatHost chatHost,
                        ConnectionChipComponent connectionChipComponent, ChatToolCatalog toolCatalog,
                        ChatCommandCatalog commandCatalog) {

    public String modelLabel(String model) {
        return ModelLabel.of(llmConfigService, environment, model);
    }

    public boolean dirChoice() {
        return runtime.management().workingDirectoryBrowser().allowsChoice();
    }
}
