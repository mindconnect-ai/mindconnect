package ai.mindconnect.credentials.jackson;

import ai.mindconnect.credentials.domain.ApiKeyCreds;
import ai.mindconnect.credentials.domain.FormCreds;
import ai.mindconnect.credentials.domain.OAuth2UserCreds;
import ai.mindconnect.credentials.domain.UserCredentials;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.databind.module.SimpleModule;

/**
 * The stored form of credentials, as connection files and database documents
 * hold it: each names its kind in {@code @type} — {@code oauth2}, {@code apikey}
 * or {@code form} — so it is read back as what it was. The records know no JSON
 * library; this module says what their annotations used to.
 */
public class CredentialsJsonModule extends SimpleModule {

    public CredentialsJsonModule() {
        super("mindconnect-credentials");
        setMixInAnnotation(UserCredentials.class, CredentialsMixin.class);
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "@type")
    @JsonSubTypes({
            @JsonSubTypes.Type(value = OAuth2UserCreds.class, name = "oauth2"),
            @JsonSubTypes.Type(value = ApiKeyCreds.class, name = "apikey"),
            @JsonSubTypes.Type(value = FormCreds.class, name = "form")
    })
    abstract static class CredentialsMixin {
    }
}
