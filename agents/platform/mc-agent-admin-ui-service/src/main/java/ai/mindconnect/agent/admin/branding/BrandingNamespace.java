package ai.mindconnect.agent.admin.branding;

import ai.mindconnect.namespace.domain.Email;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import lombok.Getter;
import lombok.Setter;

/**
 * Admin UI branding: the namespace block of a switch entry, the brand's namespace id and its
 * admins.
 */
@Getter
@Setter
public class BrandingNamespace {

    private String id;

    private List<String> admins = new ArrayList<>();

    private String creator;

    public void setAdmins(List<String> admins) {
        this.admins = admins == null ? new ArrayList<>() : admins;
    }

    public List<Email> addresses() {
        Set<Email> out = new LinkedHashSet<>();
        Email first = Email.parse(creator).orElse(null);
        if (first != null) out.add(first);
        for (String admin : admins) {
            Email.parse(admin).ifPresent(out::add);
        }
        return List.copyOf(out);
    }
}
