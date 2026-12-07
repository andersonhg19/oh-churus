package com.ohchurus.auth.repository;

import com.ohchurus.auth.entity.AuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    /* El CAST de :desde no es decorativo. Hibernate manda cada aparicion del
       parametro como un "?" distinto y el driver de PostgreSQL envia las
       fechas sin tipo, asi que el "? IS NULL" suelto acababa en "could not
       determine data type of parameter" y la pantalla de Auditoria nunca
       cargaba (QA A2). H2 no se entera; lo prueba
       LaConsultaDeAuditoriaCorreEnPostgresTest. */
    @Query("SELECT a FROM AuditLog a WHERE "
            + "(:actorUserId IS NULL OR a.actorUserId = :actorUserId) "
            + "AND (:entityType IS NULL OR a.entityType = :entityType) "
            + "AND (CAST(:desde AS LocalDateTime) IS NULL OR a.occurredAt >= :desde) "
            + "ORDER BY a.occurredAt DESC")
    Page<AuditLog> buscar(@Param("actorUserId") Long actorUserId,
                          @Param("entityType") String entityType,
                          @Param("desde") LocalDateTime desde,
                          Pageable pageable);

    /**
     * El borrado por retencion. Devuelve cuantas filas se fueron para que
     * quede escrito en el log: un borrado silencioso de datos historicos es
     * indistinguible de una perdida.
     */
    @Modifying
    @Query("DELETE FROM AuditLog a WHERE a.occurredAt < :limite")
    int borrarAnterioresA(@Param("limite") LocalDateTime limite);

    /**
     * Borrar la cuenta (Ley 1581, supresion): el rastro de lo que hizo se
     * queda, pero sin su correo. Se reemplaza por el correo anonimizado.
     */
    @Modifying
    @Query("UPDATE AuditLog a SET a.actorEmail = :anonimo WHERE a.actorUserId = :userId")
    int anonimizarActor(@Param("userId") Long userId, @Param("anonimo") String anonimo);
}
