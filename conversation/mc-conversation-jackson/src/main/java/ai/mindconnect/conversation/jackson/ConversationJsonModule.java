package ai.mindconnect.conversation.jackson;

import ai.mindconnect.conversation.domain.ContentPart;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.databind.module.SimpleModule;

/**
 * The stored form of a message's content, as the file store, Postgres and the
 * REST API hold it: each part names its kind in {@code kind} — {@code text},
 * {@code image} or {@code file} — so it is read back as what it was. The
 * records know no JSON library; this module says what their annotations used to.
 */
public class ConversationJsonModule extends SimpleModule {

    public ConversationJsonModule() {
        super("mindconnect-conversation");
        setMixInAnnotation(ContentPart.class, ContentPartMixin.class);
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "kind")
    @JsonSubTypes({
            @JsonSubTypes.Type(value = ContentPart.Text.class, name = "text"),
            @JsonSubTypes.Type(value = ContentPart.Image.class, name = "image"),
            @JsonSubTypes.Type(value = ContentPart.File.class, name = "file")
    })
    abstract static class ContentPartMixin {
    }
}
