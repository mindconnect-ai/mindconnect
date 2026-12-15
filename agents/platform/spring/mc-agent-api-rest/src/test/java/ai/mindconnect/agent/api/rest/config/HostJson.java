package ai.mindconnect.agent.api.rest.config;

import ai.mindconnect.agent.api.rest.controller.WireJson;
import java.util.List;

import ai.mindconnect.agent.api.rest.ApiRestAutoConfiguration;

import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.http.converter.ByteArrayHttpMessageConverter;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.format.support.DefaultFormattingConversionService;
import org.springframework.format.support.FormattingConversionService;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.ResourceHttpMessageConverter;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;

/** The mapper as a host makes it — the runtime's modules, {@code java.time} as text, then {@link ApiRestAutoConfiguration}. */
public final class HostJson {

    public static final ObjectMapper MAPPER = ApiRestAutoConfiguration.apiJsonMapperCustomizer().customize(
            new JsonMapperFactory(List.of(new IdJsonModule())).builder().addModule(new JavaTimeModule())
                    .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)).build();

    private HostJson() {
    }

    /** For a stand-alone MockMvc: parameters converted as the REST API converts them. */
    public static FormattingConversionService conversion() {
        var conversion = new DefaultFormattingConversionService();
        ApplicationConversionService.addApplicationConverters(conversion);
        return conversion;
    }

    /** For a stand-alone MockMvc: bytes and text as Spring reads them, JSON as the REST API writes it. */
    public static HttpMessageConverter<?>[] converters() {
        return new HttpMessageConverter<?>[] {new ByteArrayHttpMessageConverter(), new StringHttpMessageConverter(),
                new ResourceHttpMessageConverter(), new MappingJackson2HttpMessageConverter(WireJson.of(MAPPER))};
    }
}
