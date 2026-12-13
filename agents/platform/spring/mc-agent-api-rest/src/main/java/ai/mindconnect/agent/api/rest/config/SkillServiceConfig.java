package ai.mindconnect.agent.api.rest.config;

import java.util.Optional;

import ai.mindconnect.agent.api.service.SkillService;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.session.directory.UserSkillDirectory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Makes the {@link SkillService} the REST API and the admin screens share, on the skill store as the
 * application's beans hold it, so that a host's own guard on writing skills applies too. The users' own skill
 * files are optional in a host application.
 */
@Configuration
public class SkillServiceConfig {

    @Bean
    SkillService skillService(SkillRepository skillRepository, ObjectProvider<UserSkillDirectory> userSkillDirectory) {
        return new SkillService(skillRepository, () -> Optional.ofNullable(userSkillDirectory.getIfAvailable()));
    }
}
