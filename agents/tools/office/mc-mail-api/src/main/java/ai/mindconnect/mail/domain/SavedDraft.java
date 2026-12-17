package ai.mindconnect.mail.domain;

import java.util.Objects;

/**
 * Where a saved draft is now, and which draft it took the place of.
 *
 * @param location        the drafts folder it went into
 * @param id              its id there, or null when the provider did not say
 * @param replacedSubject the subject of the draft it replaced, or null for a new draft
 */
public record SavedDraft(Location location, String id, String replacedSubject) {

    public SavedDraft {
        Objects.requireNonNull(location, "location");
    }
}
