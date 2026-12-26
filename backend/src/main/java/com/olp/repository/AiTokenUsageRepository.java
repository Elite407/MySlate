package com.olp.repository;

import com.olp.entity.AiTokenUsage;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AiTokenUsageRepository extends JpaRepository<AiTokenUsage, Long> {
}
