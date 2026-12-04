package com.ohchurus.budget.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Ola 7.13: el valor de una bolsa (programado PROVISION) en UN mes, distinto
 * del de siempre. 0 = "no aplica este mes". Sin fila, manda el programado.
 */
@Entity
@Table(name = "oc_budget_provision_month")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProvisionMonth {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long scheduledMovementId;

    /** La clave de la ocurrencia (la misma que Movement.periodStart). */
    @Column(nullable = false)
    private LocalDate periodKey;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    /** La categoria de la bolsa: por ella se comparte (RLS), como los movimientos. */
    @Column(nullable = false)
    private Long categoryId;

    /** Quien hizo el ajuste. */
    @Column(nullable = false)
    private Long userId;

    @CreationTimestamp
    @Column(updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    private LocalDateTime updatedAt;
}
