package org.ubee.beeflow.engine.configstore.repos;

import org.ubee.beeflow.engine.configstore.entities.ExternalCredential;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExternalCredentialRepository extends JpaRepository<ExternalCredential, Long> {

  Optional<ExternalCredential> findByAlias(String alias);
}
