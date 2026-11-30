package ai.mindconnect.initialdata.spring;

import ai.mindconnect.initialdata.InitialData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/**
 * Resolves a Spring resource location pattern into the entries an
 * {@code InitialDataInstaller} installs. {@code classpath:} reads the first
 * class path root that has the folder, {@code classpath*:} every jar's — the
 * pattern a host configures keeps that meaning.
 */
public final class InitialDataPatternResolver {

    private static final Logger log = LoggerFactory.getLogger(InitialDataPatternResolver.class);

    private InitialDataPatternResolver() {
    }

    /**
     * The resources matching {@code locationPattern}, e.g.
     * {@code "classpath*:initial-data/registries/*.json"}, in the order Spring
     * finds them. A pattern that cannot be scanned has none: seeding is not
     * worth failing a start for.
     */
    public static List<InitialData> resolve(String locationPattern) {
        Resource[] resources;
        try {
            resources = new PathMatchingResourcePatternResolver().getResources(locationPattern);
        } catch (IOException e) {
            log.warn("Cannot scan initial data at {}: {}", locationPattern, e.getMessage());
            return List.of();
        }
        return Arrays.stream(resources)
                .filter(resource -> resource.getFilename() != null)
                .map(resource -> new InitialData(resource.getFilename(), resource::getInputStream))
                .toList();
    }
}
