package ai.mindconnect.agent.api.rest.dto;


import java.util.List;

public record UpdateToolsRequest(List<AgentToolJson> tools) {}
