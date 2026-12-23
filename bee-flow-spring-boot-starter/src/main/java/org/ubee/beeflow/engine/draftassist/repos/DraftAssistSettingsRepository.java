package org.ubee.beeflow.engine.draftassist.repos;

import org.springframework.data.jpa.repository.JpaRepository;
import org.ubee.beeflow.engine.draftassist.entities.DraftAssistSettings;

public interface DraftAssistSettingsRepository
    extends JpaRepository<DraftAssistSettings, Short> {}
