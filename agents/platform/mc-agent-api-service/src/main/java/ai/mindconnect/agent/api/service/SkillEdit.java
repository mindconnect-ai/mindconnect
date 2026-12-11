package ai.mindconnect.agent.api.service;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * What a client changes of a stored skill, as {@link SkillService} takes it and the REST API reads it. A field
 * left out ({@code null}) keeps what is stored; {@code ""} clears {@code description}, puts the skill back into
 * the default {@code group}, and is refused for {@code name} and {@code instructions}, which a skill cannot be
 * without. {@code tools} replaces the whole list, {@code []} clears it. A new skill is switched on unless
 * {@code enabled} says otherwise.
 *
 * @param version the skill's version as the client read it: a save over a later one is refused; without one the
 *                change is made to the skill as stored
 * @param tools   the tools the instructions expect, named to the model, never granted
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SkillEdit(Long version, String name, String description, String group, String instructions,
                        List<String> tools, Boolean enabled) {
}
