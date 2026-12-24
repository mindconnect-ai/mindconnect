package ai.mindconnect.shell.contribution;

import java.util.Objects;

/**
 * The one thing a screen shows, by a type every module can name ({@code crm.contact}) and its id: the seam through
 * which a module adds to another module's screen without depending on it.
 */
public record ShellSubject(String type, String id) {

    public ShellSubject {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(id, "id");
    }

    public boolean is(String type) {
        return this.type.equals(type);
    }
}
