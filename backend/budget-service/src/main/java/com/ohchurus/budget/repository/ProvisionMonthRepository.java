package com.ohchurus.budget.repository;

import com.ohchurus.budget.entity.ProvisionMonth;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface ProvisionMonthRepository extends JpaRepository<ProvisionMonth, Long> {

    List<ProvisionMonth> findByScheduledMovementIdIn(Collection<Long> programados);

    List<ProvisionMonth> findByScheduledMovementId(Long programado);

    Optional<ProvisionMonth> findByScheduledMovementIdAndPeriodKey(Long programado, LocalDate clave);

    /** Al cambiar el calendario o la clase del programado: los ajustes desde ese mes ya no aplican. */
    long deleteByScheduledMovementIdAndPeriodKeyGreaterThanEqual(Long programado, LocalDate desde);
}
