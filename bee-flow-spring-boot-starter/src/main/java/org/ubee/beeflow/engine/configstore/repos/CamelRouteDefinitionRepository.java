package org.ubee.beeflow.engine.configstore.repos;

import org.ubee.beeflow.engine.configstore.entities.CamelRouteDefinition;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CamelRouteDefinitionRepository extends JpaRepository<CamelRouteDefinition, Long> {

  Optional<CamelRouteDefinition> findByNodeId(String nodeId);

  List<CamelRouteDefinition> findAllByEnabledTrue();
}
