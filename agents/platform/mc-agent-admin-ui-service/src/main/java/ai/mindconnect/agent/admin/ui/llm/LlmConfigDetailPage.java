package ai.mindconnect.agent.admin.ui.llm;

import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiDetail;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Read-only detail view of a single LLM configuration with Edit and
 * Delete actions in the header — none for a config the application's
 * configuration states: it is changed there, and says so; it has an
 * Access button instead, its edit form being none. The config's Pricing
 * section, where the host keeps prices, sits underneath.
 */
final class LlmConfigDetailPage {

    /** How a config of the application's configuration is marked. */
    public static final String FROM_CONFIGURATION = "from the application's configuration (read-only)";

    private final LlmConfig config;
    private final UiNode pricing;
    private final boolean fromConfiguration;

    /** @param pricing the config's Pricing section, or null where the host keeps no prices */
    public LlmConfigDetailPage(LlmConfig config, UiNode pricing, boolean fromConfiguration) {
        this.config = config;
        this.pricing = pricing;
        this.fromConfiguration = fromConfiguration;
    }

    private String id() {
        return "llm-config-detail-" + config.id().value();
    }

    public UiPage render() {
        String url = "/admin/llm-configs/" + config.id().value();
        if (pricing == null) return UiPage.of(url, content());
        return UiPage.of(url, UiStack.of("llm-config-page").gap(16).child(content()).child(pricing));
    }

    private UiDetail content() {
        UiDetail detail = UiDetail.of(id(), config.name())
                .field(UiField.text("name", "Name", config.name()))
                .field(UiField.bool("isAlias", "Is Alias", config.isAlias()))
                .field(UiField.text("delegatesTo", "Delegates To", config.delegatesTo()))
                .field(UiField.text("provider", "Provider",
                        config.provider() != null ? config.provider().id() : null))
                .field(UiField.text("type", "Type", config.type().label()));
        // A transcription call has no capabilities or sampling knobs.
        boolean speech = config.isSpeechToText();
        if (!speech) {
            detail.field(UiField.text("capabilities", "Capabilities", capabilitiesSummary(config)));
        }
        detail.field(UiField.text("model", "Model", config.model()))
                .field(UiField.text("baseUrl", "Base URL", config.baseUrl()))
                .field(UiField.text("apiKey", "API Key", "••••••••"));
        if (!speech) {
            detail.field(UiField.number("defaultTemperature", "Temperature", config.defaultTemperature()))
                    .field(UiField.number("maxOutputTokens", "Max Output Tokens", config.maxOutputTokens()))
                    .field(UiField.number("contextWindowTokens", "Context Window",
                            config.contextWindowTokens()));
        }
        detail.field(UiField.text("retry", "Retry on rate limit", retrySummary(config)))
                .field(UiField.text("maxConcurrentRequests", "Max Concurrent Requests",
                        config.rateLimit() == null ? "Unlimited"
                                : String.valueOf(config.rateLimit().maxConcurrentRequests())))
                .field(UiField.text("fallbackModels", "Fallback models (on rate limit)",
                        config.hasFallbackModels()
                                ? String.join(" → ", config.fallbackModels()) : "None"));
        if (fromConfiguration) {
            detail.field(UiField.text("source", "Source", FROM_CONFIGURATION));
            // No form to carry the "Access" field: who may pick it opens in a dialog.
            detail.action(UiAction.secondary("access", "Access").icon("lock").dispatch("GET", "/admin/api/access/"
                    + "llm-configs/" + URLEncoder.encode(config.name(), StandardCharsets.UTF_8).replace("+", "%20")));
        } else {
            detail.action(UiAction.primary("edit", "Edit").icon("edit")
                    .dispatch("GET", "/admin/api/llm-configs/" + config.id().value() + "/edit"));
        }
        detail.action(UiAction.secondary("test", "Test").icon("flash")
                .dispatch("GET", "/admin/api/llm-configs/" + config.id().value() + "/test"));
        if (!fromConfiguration) {
            detail.action(UiAction.danger("delete", "Delete").icon("delete")
                    .confirm("Delete config '" + config.name() + "'?")
                    .dispatch("DELETE", "/admin/api/llm-configs/" + config.id().value()));
        }
        detail.link(UiLink.of("back", "/admin/llm-configs", "← Back to LLM Configs"));
        if (config.provider() != null) {
            for (var spec : config.provider().additionalParams(config.type())) {
                detail.field(UiField.text(spec.key(), spec.label(),
                        paramOrDash(config, spec.key())));
            }
        }
        return detail;
    }

    private static String paramOrDash(LlmConfig config, String key) {
        if (config.additionalParams() == null) return "—";
        Object v = config.additionalParams().get(key);
        return v == null || v.toString().isBlank() ? "—" : v.toString();
    }

    /**
     * The effective capabilities by label — the declared ones, or the
     * provider's default marked as such; "none" for a config that declared
     * the empty set, "—" when nothing applies (an alias).
     */
    private static String capabilitiesSummary(LlmConfig config) {
        var effective = config.effectiveCapabilities();
        if (effective.isEmpty()) return config.declaresCapabilities() ? "none (declared)" : "—";
        String labels = effective.stream()
                .map(ai.mindconnect.llm.management.domain.LlmCapability::label)
                .collect(java.util.stream.Collectors.joining(", "));
        return config.declaresCapabilities() ? labels : labels + " (" + config.provider() + " default)";
    }

    /** Human-readable one-liner for the retry policy, or "Off" when none is set. */
    private static String retrySummary(LlmConfig config) {
        var r = config.retry();
        if (r == null || !r.enabled()) return "Off";
        return r.maxAttempts() + " attempts, backoff " + r.baseBackoffMillis()
                + "–" + r.maxBackoffMillis() + " ms";
    }
}
