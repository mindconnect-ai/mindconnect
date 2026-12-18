package ai.mindconnect.vectorstore.adapter.file;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.plugin.VectorStorePersistence;
import ai.mindconnect.vectorstore.port.out.IndexDefinitionRepository;
import ai.mindconnect.vectorstore.port.out.VectorStoreDefinitionRepository;
import ai.mindconnect.vectorstore.port.out.VectorStoreMemberRepository;
import ai.mindconnect.vectorstore.port.out.VectorStoreTemplateRepository;
import ai.mindconnect.vectorstore.service.StoredDefinition;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.nio.file.Path;
import java.util.List;

/**
 * The vector stores' records on files, per namespace:
 * {@code <dataDir>/<namespace>/vector-stores/{templates,instances,members,indexes}/<key>.json}.
 */
public final class FileVectorStorePersistence implements VectorStorePersistence {

    private final FileVectorStoreTemplateRepository templateRepository;
    private final FileVectorStoreDefinitionRepository definitionRepository;
    private final FileIndexDefinitionRepository indexRepository;
    private final FileVectorStoreMemberRepository memberRepository;

    public FileVectorStorePersistence(Path dataDir, ScopeSupplier scope, JsonMapperFactory jsonMapperFactory) {
        ObjectMapper json = jsonMapperFactory.create()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                // isPgvector() is a question, not a property: the records keep the keys they always had.
                .setVisibility(PropertyAccessor.IS_GETTER, JsonAutoDetect.Visibility.NONE);
        JsonDirectory<List<EntityRef>> memberDirectory = new JsonDirectory<>(dataDir, "members", scope, json,
                json.getTypeFactory().constructCollectionType(List.class, EntityRef.class));
        this.templateRepository = new FileVectorStoreTemplateRepository(new JsonDirectory<>(dataDir, "templates", scope, json,
                json.constructType(VectorStoreTemplate.class)));
        this.definitionRepository = new FileVectorStoreDefinitionRepository(new JsonDirectory<>(dataDir, "instances", scope,
                json, json.constructType(StoredDefinition.class)), memberDirectory);
        this.indexRepository = new FileIndexDefinitionRepository(new JsonDirectory<>(dataDir, "indexes", scope, json,
                json.constructType(IndexDefinition.class)));
        this.memberRepository = new FileVectorStoreMemberRepository(memberDirectory);
    }

    @Override
    public VectorStoreTemplateRepository templates() {
        return templateRepository;
    }

    @Override
    public VectorStoreDefinitionRepository definitions() {
        return definitionRepository;
    }

    @Override
    public IndexDefinitionRepository indexes() {
        return indexRepository;
    }

    @Override
    public VectorStoreMemberRepository members() {
        return memberRepository;
    }
}
