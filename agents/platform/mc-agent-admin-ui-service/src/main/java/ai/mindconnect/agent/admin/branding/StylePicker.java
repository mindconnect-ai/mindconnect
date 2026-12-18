package ai.mindconnect.agent.admin.branding;

import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/**
 * Admin UI branding: the style-picker block, whether the header's theme picker shows and which
 * themes it offers; unset inherits.
 */
@Getter
@Setter
public class StylePicker {

    private Boolean disabled;

    private List<String> themes = new ArrayList<>();

    public void setThemes(List<String> themes) {
        this.themes = themes == null ? new ArrayList<>() : themes;
    }

    public List<String> themeIds() {
        return themes.stream().filter(t -> t != null && !t.isBlank()).map(String::trim).toList();
    }
}
