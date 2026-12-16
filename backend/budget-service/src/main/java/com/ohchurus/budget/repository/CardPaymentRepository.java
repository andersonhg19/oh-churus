package com.ohchurus.budget.repository;

import com.ohchurus.budget.entity.CardPayment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface CardPaymentRepository extends JpaRepository<CardPayment, Long> {

    /** El ultimo pago de la tarjeta, para mostrarlo. */
    Optional<CardPayment> findFirstByCardIdOrderByPaymentDateDescIdDesc(Long cardId);

    /** Lo que estas personas le pagaron a sus tarjetas entre dos fechas: es plata que salio del banco. */
    List<CardPayment> findByUserIdInAndPaymentDateBetween(Collection<Long> userIds, LocalDate desde, LocalDate hasta);

    /** Los pagos que una persona le hizo a sus tarjetas entre dos fechas, el mas reciente primero: para mostrarlos. */
    List<CardPayment> findByUserIdAndPaymentDateBetweenOrderByPaymentDateDescIdDesc(Long userId, LocalDate desde, LocalDate hasta);
}
