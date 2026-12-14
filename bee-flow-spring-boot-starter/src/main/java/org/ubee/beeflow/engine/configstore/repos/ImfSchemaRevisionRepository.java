package org.ubee.beeflow.engine.configstore.repos;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.ubee.beeflow.engine.configstore.entities.ImfSchemaRevision;

public interface ImfSchemaRevisionRepository extends JpaRepository<ImfSchemaRevision, Long> {

  List<ImfSchemaRevision> findBySchemaKeyOrderByRevisionNoDesc(String schemaKey);

  Optional<ImfSchemaRevision> findBySchemaKeyAndRevisionNo(String schemaKey, int revisionNo);
}
