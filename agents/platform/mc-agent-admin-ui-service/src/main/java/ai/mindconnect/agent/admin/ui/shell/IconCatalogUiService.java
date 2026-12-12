package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiResponse;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Admin UI icon picker: the ids of every icon in the semantic-ui sprite as JSON, read once and cached for a day. */
@UiEndpoint(name = "IconCatalog", value = IconCatalogUiService.API, routes = "ai.mindconnect.agent.admin.ui.route")
public class IconCatalogUiService {

    public static final String API = "/admin/api/icons";

    private static final String ICON_SPRITE = "META-INF/resources/sui/icons.svg";

    private static final Pattern SYMBOL_ID = Pattern.compile("<symbol\\s+id=\"([^\"]+)\"");

    private volatile List<String> names;

    @UiGet
    public UiResponse list() {
        return UiResponse.json(names()).cacheFor(Duration.ofDays(1));
    }

    private List<String> names() {
        List<String> cached = names;
        if (cached != null) return cached;
        synchronized (this) {
            if (names == null) names = readSymbolIds();
            return names;
        }
    }

    private static List<String> readSymbolIds() {
        InputStream sprite = IconCatalogUiService.class.getClassLoader().getResourceAsStream(ICON_SPRITE);
        if (sprite == null) return List.of();
        List<String> ids = new ArrayList<>();
        try (var reader = new BufferedReader(new InputStreamReader(sprite, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                Matcher m = SYMBOL_ID.matcher(line);
                while (m.find()) ids.add(m.group(1));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Collections.sort(ids);
        return List.copyOf(ids);
    }
}
