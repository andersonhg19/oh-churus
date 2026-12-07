package com.ohchurus.budget.repository;

import com.ohchurus.budget.entity.HouseholdInvitation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface HouseholdInvitationRepository extends JpaRepository<HouseholdInvitation, Long> {

    Optional<HouseholdInvitation> findByCodeHash(String codeHash);

    List<HouseholdInvitation> findByInvitedUserIdAndStatus(Long invitedUserId, String status);

    List<HouseholdInvitation> findByHouseholdIdAndStatus(Long householdId, String status);
}
