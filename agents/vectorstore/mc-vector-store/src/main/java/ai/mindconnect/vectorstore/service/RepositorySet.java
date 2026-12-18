package ai.mindconnect.vectorstore.service;

import ai.mindconnect.vectorstore.port.out.IndexDefinitionRepository;
import ai.mindconnect.vectorstore.port.out.VectorStoreDefinitionRepository;
import ai.mindconnect.vectorstore.port.out.VectorStoreMemberRepository;
import ai.mindconnect.vectorstore.port.out.VectorStoreTemplateRepository;

/** The four repositories the vector stores keep in one place — memory, files or a database. */
public record RepositorySet(VectorStoreTemplateRepository templateRepository,
                            VectorStoreDefinitionRepository definitionRepository,
                            IndexDefinitionRepository indexRepository, VectorStoreMemberRepository memberRepository) {}
