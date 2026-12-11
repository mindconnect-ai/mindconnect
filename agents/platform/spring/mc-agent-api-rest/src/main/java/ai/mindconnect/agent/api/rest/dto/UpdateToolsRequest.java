package ai.mindconnect.agent.api.rest.dto;


import ai.mindconnect.agent.api.service.AgentTool;

import java.util.List;

public record UpdateToolsRequest(List<AgentTool> tools) {}
