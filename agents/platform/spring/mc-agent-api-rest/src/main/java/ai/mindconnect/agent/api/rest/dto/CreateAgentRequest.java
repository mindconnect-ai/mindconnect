package ai.mindconnect.agent.api.rest.dto;

public record CreateAgentRequest(
        String name,
        String description,
        String systemPrompt,
        String welcomeMessage,
        String llmConfigName
) {}
