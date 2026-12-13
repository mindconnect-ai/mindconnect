package ai.mindconnect.agent.chat.ui.common;

import ai.mindconnect.agent.chat.ui.component.ModelLabel;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.ui.shared.ChatHost;
import ai.mindconnect.agent.ui.shared.ConnectionChipComponent;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.port.in.LlmConfigService;

/** Chat UI: what the host sets the chat up with, from its models and voice to the tools it offers. */
public record ChatSetup(LlmConfigService llmConfigService, EnvVarResolver environment, String voicePath,
                        WorkingDirPolicy workingDirPolicy, ChatHost chatHost,
                        ConnectionChipComponent connectionChipComponent, ChatToolCatalog toolCatalog) {

    public String modelLabel(String model) {
        return ModelLabel.of(llmConfigService, environment, model);
    }

    public boolean dirChoice() {
        return workingDirPolicy.allowsChoice();
    }
}
