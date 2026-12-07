package com.ohchurus.auth.repository;

import com.ohchurus.auth.entity.TokenDeUnSoloUso;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface TokenDeUnSoloUsoRepository extends JpaRepository<TokenDeUnSoloUso, Long> {

    Optional<TokenDeUnSoloUso> findByTokenHash(String tokenHash);

    /** El ultimo emitido para esa persona y proposito (para no mandar diez correos seguidos). */
    Optional<TokenDeUnSoloUso> findFirstByUserIdAndPurposeOrderByCreatedAtDesc(
            Long userId, TokenDeUnSoloUso.Proposito purpose);

    /** Usar uno invalida los demas del mismo proposito: solo vale el ultimo enlace usado. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE TokenDeUnSoloUso t SET t.usedAt = :ahora "
            + "WHERE t.userId = :userId AND t.purpose = :proposito AND t.usedAt IS NULL")
    int gastarTodos(@Param("userId") Long userId,
                    @Param("proposito") TokenDeUnSoloUso.Proposito proposito,
                    @Param("ahora") LocalDateTime ahora);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM TokenDeUnSoloUso t WHERE t.userId = :userId")
    int borrarDe(@Param("userId") Long userId);
}
