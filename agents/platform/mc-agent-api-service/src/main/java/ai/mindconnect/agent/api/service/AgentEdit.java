package ai.mindconnect.agent.api.service;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * What a client changes of an agent, as {@link AgentService} takes it and the REST API reads it. A field left
 * out ({@code null}) keeps what is stored; its empty value clears it — {@code ""}, {@code []}, <code>{}</code>,
 * and {@code 0} for {@code maxToolResultChars}. {@code name}, {@code llmConfigName} and {@code maxIterations}
 * cannot be cleared. {@code tools} replaces the whole list.
 *
 * @param version            the agent's version as the client read it: a save over a later one is refused;
 *                           without one the change is made to the agent as stored
 * @param maxToolResultChars how much of one tool result the model is shown at a time
 * @param memory             the memory setting, as the memory capability reads it
 * @param subAgents          the agents it may call; {@code callableAgents} is read as well
 * @param callable           whether other agents may call it
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AgentEdit(Long version, String name, String description, String systemPrompt, String welcomeMessage,
                        String group, String icon, String llmConfigName, Integer maxIterations,
                        Integer maxToolResultChars, Map<String, Object> memory, Skills skills,
                        @JsonAlias("callableAgents") List<String> subAgents, Boolean callable,
                        List<String> responseReviewers, List<AgentTool> tools) {

    /** Which skills the agent may load: {@code ALL}, {@code NONE} or {@code SPECIFIC} with the names. */
    public record Skills(String mode, List<String> names) {

        public static final String ALL = "ALL";
        public static final String NONE = "NONE";
        public static final String SPECIFIC = "SPECIFIC";
    }

    /** An edit that changes nothing: the start for one that changes a field or two. */
    public static AgentEdit none() {
        return new AgentEdit(null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null);
    }

    public AgentEdit withVersion(Long changed) {
        return new AgentEdit(changed, name, description, systemPrompt, welcomeMessage, group, icon, llmConfigName,
                maxIterations, maxToolResultChars, memory, skills, subAgents, callable, responseReviewers, tools);
    }

    public AgentEdit withName(String changed) {
        return new AgentEdit(version, changed, description, systemPrompt, welcomeMessage, group, icon, llmConfigName,
                maxIterations, maxToolResultChars, memory, skills, subAgents, callable, responseReviewers, tools);
    }

    public AgentEdit withDescription(String changed) {
        return new AgentEdit(version, name, changed, systemPrompt, welcomeMessage, group, icon, llmConfigName,
                maxIterations, maxToolResultChars, memory, skills, subAgents, callable, responseReviewers, tools);
    }

    public AgentEdit withSystemPrompt(String changed) {
        return new AgentEdit(version, name, description, changed, welcomeMessage, group, icon, llmConfigName,
                maxIterations, maxToolResultChars, memory, skills, subAgents, callable, responseReviewers, tools);
    }

    public AgentEdit withWelcomeMessage(String changed) {
        return new AgentEdit(version, name, description, systemPrompt, changed, group, icon, llmConfigName,
                maxIterations, maxToolResultChars, memory, skills, subAgents, callable, responseReviewers, tools);
    }

    public AgentEdit withGroup(String changed) {
        return new AgentEdit(version, name, description, systemPrompt, welcomeMessage, changed, icon, llmConfigName,
                maxIterations, maxToolResultChars, memory, skills, subAgents, callable, responseReviewers, tools);
    }

    public AgentEdit withIcon(String changed) {
        return new AgentEdit(version, name, description, systemPrompt, welcomeMessage, group, changed, llmConfigName,
                maxIterations, maxToolResultChars, memory, skills, subAgents, callable, responseReviewers, tools);
    }

    public AgentEdit withLlmConfigName(String changed) {
        return new AgentEdit(version, name, description, systemPrompt, welcomeMessage, group, icon, changed,
                maxIterations, maxToolResultChars, memory, skills, subAgents, callable, responseReviewers, tools);
    }

    public AgentEdit withMaxIterations(Integer changed) {
        return new AgentEdit(version, name, description, systemPrompt, welcomeMessage, group, icon, llmConfigName,
                changed, maxToolResultChars, memory, skills, subAgents, callable, responseReviewers, tools);
    }

    public AgentEdit withMaxToolResultChars(Integer changed) {
        return new AgentEdit(version, name, description, systemPrompt, welcomeMessage, group, icon, llmConfigName,
                maxIterations, changed, memory, skills, subAgents, callable, responseReviewers, tools);
    }

    public AgentEdit withMemory(Map<String, Object> changed) {
        return new AgentEdit(version, name, description, systemPrompt, welcomeMessage, group, icon, llmConfigName,
                maxIterations, maxToolResultChars, changed, skills, subAgents, callable, responseReviewers, tools);
    }

    public AgentEdit withSkills(Skills changed) {
        return new AgentEdit(version, name, description, systemPrompt, welcomeMessage, group, icon, llmConfigName,
                maxIterations, maxToolResultChars, memory, changed, subAgents, callable, responseReviewers, tools);
    }

    public AgentEdit withSubAgents(List<String> changed) {
        return new AgentEdit(version, name, description, systemPrompt, welcomeMessage, group, icon, llmConfigName,
                maxIterations, maxToolResultChars, memory, skills, changed, callable, responseReviewers, tools);
    }

    public AgentEdit withCallable(Boolean changed) {
        return new AgentEdit(version, name, description, systemPrompt, welcomeMessage, group, icon, llmConfigName,
                maxIterations, maxToolResultChars, memory, skills, subAgents, changed, responseReviewers, tools);
    }

    public AgentEdit withResponseReviewers(List<String> changed) {
        return new AgentEdit(version, name, description, systemPrompt, welcomeMessage, group, icon, llmConfigName,
                maxIterations, maxToolResultChars, memory, skills, subAgents, callable, changed, tools);
    }

    public AgentEdit withTools(List<AgentTool> changed) {
        return new AgentEdit(version, name, description, systemPrompt, welcomeMessage, group, icon, llmConfigName,
                maxIterations, maxToolResultChars, memory, skills, subAgents, callable, responseReviewers, changed);
    }
}
