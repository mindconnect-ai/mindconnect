package ai.mindconnect.agent.api.rest.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.agent.api.service.skill.SkillApiService;
import ai.mindconnect.agent.api.service.skill.SkillEditingService;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Makes the {@link SkillEditingService} the REST API and the admin screens share, on the skill store as the
 * application's beans hold it, so that a host's own guard on writing skills applies too. The users' own skill
 * files are optional in a host application: the service asks the runtime for them.
 */
@Configuration
public class SkillServiceConfig {

    @Bean
    SkillEditingService skillEditingService(SkillRepository skillRepository, ManagementRuntime runtime) {
        return new SkillEditingService(skillRepository, runtime);
    }

    @Bean
    SkillApiService skillApiService(SkillEditingService skillEditingService, LocalManagementRuntime runtime,
                                    ObjectMapper json) {
        return new SkillApiService(skillEditingService, runtime.scopeSupplier(), json);
    }
}
