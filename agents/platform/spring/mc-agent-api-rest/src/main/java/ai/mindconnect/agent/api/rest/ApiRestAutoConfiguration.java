package ai.mindconnect.agent.api.rest;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationExcludeFilter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * Brings the REST API up wherever this jar is on the classpath, so a host
 * needs nothing but the dependency.
 */
@AutoConfiguration
@ConditionalOnWebApplication
@ComponentScan(basePackages = "ai.mindconnect.agent.api.rest",
        excludeFilters = @ComponentScan.Filter(type = FilterType.CUSTOM, classes = AutoConfigurationExcludeFilter.class))
public class ApiRestAutoConfiguration {
}
