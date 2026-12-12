package ai.mindconnect.agent.api.rest.config;

import java.nio.file.Path;

import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.jackson.TurnMessageJsonModule;
import ai.mindconnect.jackson.plugin.JsonMapperCustomizer;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.StringSchema;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * How the REST API writes the runtime's types: a message and its parts as a session file keeps them
 * ({@link TurnMessageJsonModule}), a path as the plain path rather than a {@code file://} URI. Given
 * to the host's mapper, which the stores share. They are unaffected: messages, their parts and
 * steering are stored through {@code TurnMessageConverter} as maps, and directories as strings.
 */
@Configuration(proxyBeanMethods = false)
public class ApiJsonConfig {

    static {
        // The OpenAPI schema would describe the Java types, not what the module writes.
        SpringDocUtils.getConfig()
                .replaceWithSchema(TurnMessage.class, new ObjectSchema().description(
                        "A message as a session file keeps it: id, turnId, type, content, toolCalls, metadata"))
                .replaceWithSchema(ContentPart.class, new ObjectSchema().description(
                        "A part of a message, named by its kind: {kind: text, text} or {kind: image, source, detail} …"))
                .replaceWithSchema(Path.class, new StringSchema());
    }

    @Bean
    JsonMapperCustomizer apiJsonMapperCustomizer() {
        return mapper -> mapper.addModule(new TurnMessageJsonModule()).addModule(pathsAsText());
    }

    static SimpleModule pathsAsText() {
        return new SimpleModule("mindconnect-api-paths").addSerializer(Path.class, ToStringSerializer.instance);
    }
}
