package org.ubee.beeflow.engine.configstore.repos;

import org.ubee.beeflow.engine.configstore.entities.MappingDefinition;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MappingDefinitionRepository extends JpaRepository<MappingDefinition, Long> {

  Optional<MappingDefinition> findByMappingId(String mappingId);
}
