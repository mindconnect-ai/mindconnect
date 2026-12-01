package ai.mindconnect.agent.starter.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import ai.mindconnect.initialdata.spring.InitialDataPatternResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mcp.gateway.port.out.McpServerRepository;

/** An application without MCP seed files is the normal case: its start warns about none. */
class McpSeedLoggingTest {

    @TempDir
    Path dataDir;

    @Test
    void an_absent_seed_directory_is_not_a_warning() {
        Logger logger = (Logger) LoggerFactory.getLogger(InitialDataPatternResolver.class);
        ListAppender<ILoggingEvent> logged = new ListAppender<>();
        logged.start();
        logger.setLevel(Level.DEBUG);
        logger.addAppender(logged);
        try {
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(McpGatewayAutoConfiguration.class))
                    .withBean(JsonMapperFactory.class, () -> new JsonMapperFactory(List.of()))
                    .withInitializer(context -> context.getBeanFactory()
                            .setConversionService(ApplicationConversionService.getSharedInstance()))
                    .withPropertyValues("mindconnect.data.base-dir=" + dataDir,
                            "mindconnect.mcp.container-runtime=nothing-here")
                    .run(context -> assertThat(context.getBean(McpServerRepository.class)).isNotNull());
        } finally {
            logger.detachAppender(logged);
        }

        assertThat(logged.list).filteredOn(event -> event.getLevel().isGreaterOrEqual(Level.WARN)).isEmpty();
        assertThat(logged.list).extracting(ILoggingEvent::getFormattedMessage)
                .anyMatch(message -> message.startsWith("No initial data at classpath:initial-data/mcp-servers/"));
    }
}
