package ai.mindconnect.agent.admin.ui.rest;

import org.springframework.core.io.ClassPathResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Admin UI icon picker: serves the ids of every icon in the semantic-ui sprite as JSON, read once. */
@RestController
@RequestMapping("/admin/api/icons")
public class IconCatalogController {

    private static final String SPRITE_IN_SEMANTIC_UI_JAR = "META-INF/resources/sui/icons.svg";

    private static final Pattern SYMBOL_ID = Pattern.compile("<symbol\\s+id=\"([^\"]+)\"");

    private volatile List<String> names;

    @GetMapping
    public ResponseEntity<List<String>> list() throws IOException {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS))
                .body(names());
    }

    private List<String> names() throws IOException {
        List<String> cached = names;
        if (cached != null) return cached;
        synchronized (this) {
            if (names == null) names = readSymbolIdsLineByLine();
            return names;
        }
    }

    private static List<String> readSymbolIdsLineByLine() throws IOException {
        var resource = new ClassPathResource(SPRITE_IN_SEMANTIC_UI_JAR);
        if (!resource.exists()) return List.of();
        List<String> ids = new ArrayList<>();
        try (var reader = new BufferedReader(
                new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                Matcher m = SYMBOL_ID.matcher(line);
                while (m.find()) ids.add(m.group(1));
            }
        }
        Collections.sort(ids);
        return List.copyOf(ids);
    }
}
