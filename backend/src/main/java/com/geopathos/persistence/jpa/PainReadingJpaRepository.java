package com.geopathos.persistence.jpa;

import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

@Profile("postgres")
public interface PainReadingJpaRepository extends JpaRepository<PainReadingEntity, Long> {
    List<PainReadingEntity> findAllByOrderByRecordedAtDesc(Pageable pageable);
}
