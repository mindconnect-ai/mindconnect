package ai.mindconnect.agent.api.rest.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.agent.api.service.skill.SkillApiService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Makes the {@link SkillApiService} over the runtime's skill editing. */
@Configuration
public class SkillServiceConfig {

    @Bean
    SkillApiService skillApiService(ManagementRuntime runtime, ObjectMapper json) {
        return new SkillApiService(runtime, json);
    }
}
