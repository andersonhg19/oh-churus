package com.ohchurus.budget.repository;

import com.ohchurus.budget.entity.BudgetAllocation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface BudgetAllocationRepository extends JpaRepository<BudgetAllocation, Long> {

    Optional<BudgetAllocation> findByIdAndActiveTrue(Long id);

    // Find allocation for a specific category in a specific period
    Optional<BudgetAllocation> findByCategoryIdAndPeriodStartAndActiveTrue(Long categoryId, LocalDate periodStart);

    // Household-aware: personal + household allocations for a user
    @Query("SELECT a FROM BudgetAllocation a WHERE a.active = true AND a.periodStart = :periodStart " +
            "AND (a.userId = :userId OR a.householdId IN :householdIds)")
    List<BudgetAllocation> findAllForUserAndHousehold(@Param("userId") Long userId,
                                                       @Param("householdIds") List<Long> householdIds,
                                                       @Param("periodStart") LocalDate periodStart);

    /**
     * Las del periodo, VIVAS O BORRADAS. La copia automatica no repone una
     * categoria cuya asignacion se borro a proposito este mes: borrar es
     * "este mes no", igual que borrar un pendiente.
     */
    @Query("SELECT a FROM BudgetAllocation a WHERE a.periodStart = :periodStart " +
            "AND (a.userId = :userId OR a.householdId IN :householdIds)")
    List<BudgetAllocation> findAllForUserAndHouseholdIncluyendoBorradas(@Param("userId") Long userId,
                                                                        @Param("householdIds") List<Long> householdIds,
                                                                        @Param("periodStart") LocalDate periodStart);

    List<BudgetAllocation> findByUserIdAndPeriodStart(Long userId, LocalDate periodStart);

    // Personal only for a user
    List<BudgetAllocation> findByUserIdAndPeriodStartAndActiveTrue(Long userId, LocalDate periodStart);

    /* Al expulsar a alguien del hogar, sus asignaciones sobre categorias de ese
       hogar quedaban huerfanas: seguian activas y contando en un presupuesto
       cuya categoria el expulsado ya no ve. Estas dos consultas las recogen
       para desactivarlas. */
    List<BudgetAllocation> findByUserIdAndActiveTrueAndCategoryIdIn(Long userId, List<Long> categoryIds);

    List<BudgetAllocation> findByUserIdAndHouseholdIdAndActiveTrue(Long userId, Long householdId);
}
