package org.ubee.beeflow.engine.configstore.repos;

import org.springframework.data.jpa.repository.JpaRepository;
import org.ubee.beeflow.engine.configstore.entities.ImfSchemaDefinition;

public interface ImfSchemaDefinitionRepository extends JpaRepository<ImfSchemaDefinition, String> {}
