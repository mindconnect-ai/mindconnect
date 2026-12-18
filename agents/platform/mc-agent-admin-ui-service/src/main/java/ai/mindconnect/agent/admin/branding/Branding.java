package ai.mindconnect.agent.admin.branding;

import ai.mindconnect.namespace.domain.Email;

import java.util.List;

/**
 * Admin UI and chat shell branding: one request's resolved branding (title, logo, tab, theme,
 * stylesheets, picker, namespace) that header and shell read instead of the configuration.
 */
public record Branding(String title, String documentTitle, String logo, String logoHref,
                       String favicon, String theme, List<String> stylesheets,
                       boolean pickerDisabled, List<String> pickerThemes,
                       String namespace, List<Email> namespaceAdmins) {

    public Branding {
        stylesheets = stylesheets == null ? List.of() : List.copyOf(stylesheets);
        pickerThemes = pickerThemes == null ? List.of() : List.copyOf(pickerThemes);
        namespaceAdmins = namespaceAdmins == null ? List.of() : List.copyOf(namespaceAdmins);
    }

    public boolean hasNamespace() {
        return namespace != null && !namespaceAdmins.isEmpty();
    }

    public static final String PICKER_OFF = "off";

    public String pickerAttribute() {
        if (pickerDisabled) return PICKER_OFF;
        return String.join(" ", pickerThemes);
    }
}
