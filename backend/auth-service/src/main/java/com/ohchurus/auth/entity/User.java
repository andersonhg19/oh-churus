package com.ohchurus.auth.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "oc_auth_user")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, unique = true, length = 150)
    private String email;

    @Column(nullable = false)
    private String password;

    @Column(nullable = false)
    @Builder.Default
    private Integer budgetStartDay = 1;

    @Column(nullable = false)
    @Builder.Default
    private Boolean active = true;

    /**
     * La moneda y los decimales de esta persona.
     *
     * NULO SIGNIFICA "lo que diga la configuracion global", no "sin moneda".
     * Por eso no llevan valor por defecto: con un DEFAULT en la columna, cada
     * cuenta se quedaria congelada con la moneda que hubiera el dia en que se
     * creo, y cambiar la global no le serviria de nada a nadie.
     */
    @Column(length = 10)
    private String currency;

    @Column(name = "decimal_places")
    private Integer decimalPlaces;

    /**
     * Los roles de esta persona.
     *
     * PEREZOSO Y SIN CASCADA, y las dos cosas a proposito. En los proyectos que
     * sirvieron de referencia esta relacion esta declarada EAGER y con
     * CascadeType.ALL: lo primero arrastra los roles en cada consulta de
     * usuario aunque solo se quiera el nombre, y lo segundo hace que borrar un
     * usuario intente borrar los roles, que son de todos.
     *
     * Como es perezoso, quien necesite los roles fuera de una transaccion los
     * pide explicitamente con findByEmailAndActiveTrueWithRoles.
     */
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
            name = "oc_auth_user_role",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "role_id")
    )
    @Builder.Default
    private Set<Role> roles = new HashSet<>();

    /** Cuando se verifico el correo. Nulo: sin verificar (entrar no lo exige). */
    @Column(name = "email_verified_at")
    private LocalDateTime emailVerifiedAt;

    /**
     * Autorizacion del tratamiento de datos (Ley 1581, art. 9): cuando y que
     * version de la politica de privacidad acepto. Hay que poder probarla.
     */
    @Column(name = "privacy_accepted_at")
    private LocalDateTime privacyAcceptedAt;

    @Column(name = "privacy_version", length = 20)
    private String privacyVersion;

    /**
     * La version de las sesiones (V11). Cada token lleva firmada la version
     * con la que se emitio; subirla anula todos los tokens anteriores.
     */
    @Column(name = "token_version", nullable = false)
    @Builder.Default
    private Integer tokenVersion = 0;

    /** Cuenta borrada por su duena: la fila queda anonimizada. */
    @Column(name = "erased_at")
    private LocalDateTime erasedAt;

    @CreationTimestamp
    @Column(updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    private LocalDateTime updatedAt;

    /**
     * Deja sin valor todos los tokens emitidos hasta ahora. Se llama al
     * cambiar o recuperar la contrasena y al borrar la cuenta.
     */
    public void revocarSesiones() {
        tokenVersion = (tokenVersion == null ? 0 : tokenVersion) + 1;
    }

    public boolean tieneRol(String nombreDelRol) {
        return roles != null && roles.stream()
                .anyMatch(r -> Boolean.TRUE.equals(r.getActive()) && r.getName().equals(nombreDelRol));
    }
}
