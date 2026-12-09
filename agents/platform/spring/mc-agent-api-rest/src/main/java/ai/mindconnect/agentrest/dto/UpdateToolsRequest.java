package ai.mindconnect.agentrest.dto;


import java.util.List;

public record UpdateToolsRequest(List<AgentToolJson> tools) {}
