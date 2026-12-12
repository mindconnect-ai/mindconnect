package ai.mindconnect.agent.admin.ui.vectorstore;

import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The built-in template is the {@code mindconnect.vector-store.*} properties,
 * not a file: saving under its name, or under none, is refused with a
 * reason instead of quietly doing nothing.
 */
class VectorStoreTemplateUiServiceTest {

    @Test
    void theBuiltInNameAndNoNameAreRefusedWithAReason() {
        assertThat(VectorStoreTemplateUiService.saveRefusal(VectorStoreTemplate.DEFAULT))
                .contains("built-in template")
                .contains("mindconnect.vector-store.embedding-config")
                .endsWith("nothing was saved.");
        assertThat(VectorStoreTemplateUiService.saveRefusal(" " + VectorStoreTemplate.DEFAULT + " "))
                .as("surrounding blanks do not slip past").contains("built-in template");
        assertThat(VectorStoreTemplateUiService.saveRefusal(null)).isEqualTo("The template needs a name — nothing was saved.");
        assertThat(VectorStoreTemplateUiService.saveRefusal("   ")).isEqualTo("The template needs a name — nothing was saved.");
        assertThat(VectorStoreTemplateUiService.saveRefusal("chat-uploads")).isNull();
    }
}
