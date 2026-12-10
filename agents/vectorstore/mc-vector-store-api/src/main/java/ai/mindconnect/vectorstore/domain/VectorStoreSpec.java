package ai.mindconnect.vectorstore.domain;

import java.util.Optional;

/**
 * How to create a store that does not exist yet: from which template, with which scope, for which
 * caller. An existing store keeps its own settings — consistency beats convenience.
 *
 * @param template the template to copy; empty for {@value VectorStoreTemplate#DEFAULT}
 * @param scope    the scope of a new store
 * @param caller   who asks: a chat's own upload store is created as the chat's, owned by its user
 */
public record VectorStoreSpec(Optional<String> template, StoreScope scope, VectorStoreCaller caller) {

    public VectorStoreSpec {
        template = template == null ? Optional.empty() : template.filter(t -> !t.isBlank());
        scope = scope == null ? StoreScope.GLOBAL : scope;
        caller = caller == null ? VectorStoreCaller.none() : caller;
    }

    /** The default template, global, for no caller in particular. */
    public static VectorStoreSpec of() {
        return new VectorStoreSpec(Optional.empty(), StoreScope.GLOBAL, VectorStoreCaller.none());
    }

    public VectorStoreSpec withTemplate(String template) {
        return new VectorStoreSpec(Optional.ofNullable(template), scope, caller);
    }

    public VectorStoreSpec withScope(StoreScope scope) {
        return new VectorStoreSpec(template, scope, caller);
    }

    public VectorStoreSpec withCaller(VectorStoreCaller caller) {
        return new VectorStoreSpec(template, scope, caller);
    }
}
