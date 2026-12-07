package com.ohchurus.budget.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Una invitacion a un hogar, que la persona invitada tiene que ACEPTAR.
 * Por correo (invitedUserId) o por codigo (codeHash = SHA-256 del codigo).
 * Ver V25.
 */
@Entity
@Table(name = "oc_budget_household_invitation")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class HouseholdInvitation {

    public static final String PENDIENTE = "PENDING";
    public static final String ACEPTADA = "ACCEPTED";
    public static final String RECHAZADA = "DECLINED";
    public static final String CANCELADA = "CANCELLED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "household_id", nullable = false)
    private Long householdId;

    @Column(name = "invited_by", nullable = false)
    private Long invitedBy;

    @Column(name = "invited_user_id")
    private Long invitedUserId;

    @Column(name = "code_hash", length = 64, unique = true)
    private String codeHash;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "responded_by")
    private Long respondedBy;

    @Column(name = "responded_at")
    private LocalDateTime respondedAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
