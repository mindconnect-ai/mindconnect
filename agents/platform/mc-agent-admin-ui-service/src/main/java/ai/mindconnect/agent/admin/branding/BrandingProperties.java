package ai.mindconnect.agent.admin.branding;

import ai.mindconnect.common.TestOnly;
import ai.mindconnect.namespace.domain.Email;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Admin UI branding: the mindconnect.branding.* settings, top level and per-host switch entries,
 * and their resolution per host.
 */
public class BrandingProperties extends BrandingVariant {

    public static final String DEFAULT_TITLE = "Mindconnect Agent Runtime";
    public static final String DEFAULT_LOGO = "/img/logo.svg";
    public static final String DEFAULT_LOGO_HREF = "/admin/agents";
    public static final String DEFAULT_THEME = "amethyst";
    public static final String ASSETS_PATH = "/branding";

    private Map<String, BrandingVariant> variantsInDeclaredOrder = new LinkedHashMap<>();

    private String assetsDir;

    public Map<String, BrandingVariant> getSwitch() {
        return variantsInDeclaredOrder;
    }

    public void setSwitch(Map<String, BrandingVariant> variantsInDeclaredOrder) {
        this.variantsInDeclaredOrder = variantsInDeclaredOrder == null ? new LinkedHashMap<>() : variantsInDeclaredOrder;
    }

    public String getAssetsDir() {
        return isSet(assetsDir) ? assetsDir.trim() : null;
    }

    public void setAssetsDir(String assetsDir) {
        this.assetsDir = assetsDir;
    }

    @TestOnly
    public Branding resolve() {
        return resolve(null);
    }

    public Branding resolve(String host) {
        Map.Entry<String, BrandingVariant> match = entryFor(host);
        String key = match == null ? null : match.getKey();
        BrandingVariant variant = match == null ? null : match.getValue();
        String title = firstNonBlank(variant == null ? null : variant.getTitle(), getTitle(), DEFAULT_TITLE);
        String documentTitle = firstNonBlank(variant == null ? null : variant.getDocumentTitle(),
                getDocumentTitle(), title);
        String logo = firstNonNullWithBlankMeaningNone(variant == null ? null : variant.getLogo(), getLogo(), DEFAULT_LOGO);
        String favicon = firstNonNullWithBlankMeaningNone(variant == null ? null : variant.getFavicon(), getFavicon(), logo);
        return new Branding(title, documentTitle,
                inAssetsDirIfBareFileName(logo), firstNonBlank(variant == null ? null : variant.getLogoHref(), getLogoHref(), DEFAULT_LOGO_HREF),
                inAssetsDirIfBareFileName(favicon), firstNonBlank(variant == null ? null : variant.getTheme(), getTheme(), DEFAULT_THEME),
                stylesheets(variant), pickerDisabled(variant), pickerThemes(variant),
                brandNamespaceIdOrNull(key, variant), namespaceAdmins(variant));
    }

    private Map.Entry<String, BrandingVariant> entryFor(String host) {
        String name = normalizeHost(host);
        if (name == null) return null;
        return variantsInDeclaredOrder.entrySet().stream()
                .filter(entry -> entry.getValue().matchesHost(name))
                .findFirst().orElse(null);
    }

    public java.util.Optional<String> namespaceOf(BrandingVariant variant) {
        for (Map.Entry<String, BrandingVariant> entry : variantsInDeclaredOrder.entrySet()) {
            if (entry.getValue() == variant) {
                return java.util.Optional.ofNullable(brandNamespaceIdOrNull(entry.getKey(), variant));
            }
        }
        return java.util.Optional.ofNullable(brandNamespaceIdOrNull(null, variant));
    }

    private static String brandNamespaceIdOrNull(String key, BrandingVariant variant) {
        BrandingNamespace block = variant == null ? null : variant.getNamespace();
        if (block == null) return null;
        String id = block.getId();
        return isSet(id) ? id.trim() : key;
    }

    private static List<Email> namespaceAdmins(BrandingVariant variant) {
        BrandingNamespace block = variant == null ? null : variant.getNamespace();
        return block == null ? List.of() : block.addresses();
    }

    private List<String> stylesheets(BrandingVariant variant) {
        List<String> sheets = variant == null ? List.of() : variant.stylesheetUrls();
        if (sheets.isEmpty()) sheets = stylesheetUrls();
        return sheets.stream().map(BrandingProperties::inAssetsDirIfBareFileName).toList();
    }

    private boolean pickerDisabled(BrandingVariant variant) {
        Boolean variantSays = variant == null ? null : variant.getStylePicker().getDisabled();
        if (variantSays != null) return variantSays;
        Boolean topLevel = getStylePicker().getDisabled();
        return topLevel != null && topLevel;
    }

    private List<String> pickerThemes(BrandingVariant variant) {
        List<String> themes = variant == null ? List.of() : variant.getStylePicker().themeIds();
        return themes.isEmpty() ? getStylePicker().themeIds() : themes;
    }

    static String inAssetsDirIfBareFileName(String url) {
        if (!isSet(url)) return null;
        String value = url.trim();
        if (value.startsWith("/") || value.contains("://") || value.startsWith("data:")) return value;
        return ASSETS_PATH + "/" + value;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (isSet(value)) return value.trim();
        }
        return null;
    }

    private static String firstNonNullWithBlankMeaningNone(String... values) {
        for (String value : values) {
            if (value == null) continue;
            return value.isBlank() ? null : value.trim();
        }
        return null;
    }
}
