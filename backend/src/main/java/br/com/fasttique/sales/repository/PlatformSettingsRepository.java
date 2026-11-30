package br.com.fasttique.sales.repository;

import br.com.fasttique.sales.domain.PlatformSettings;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlatformSettingsRepository extends JpaRepository<PlatformSettings, Boolean> {
}
