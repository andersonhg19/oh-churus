package com.ohchurus.auth.service.impl;

import com.ohchurus.auth.entity.Role;
import com.ohchurus.auth.entity.User;
import com.ohchurus.auth.repository.RoleRepository;
import com.ohchurus.auth.repository.UserRepository;
import com.ohchurus.auth.util.SecurityUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;

@Slf4j
@Component
public class LoadData implements CommandLineRunner {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.seed-data-enabled:true}")
    private boolean seedDataEnabled;

    /* Las claves de la semilla NO tienen valor por defecto: el repositorio es
       publico y una clave escrita aqui seria una clave conocida por todos. La
       cuenta cuya SEED_*_PASSWORD no este definida simplemente no se crea. */
    @Value("${app.seed.admin-password:${SEED_ADMIN_PASSWORD:}}")
    private String adminPassword;

    @Value("${app.seed.demo-password:${SEED_DEMO_PASSWORD:}}")
    private String demoPassword;

    @Value("${app.seed.anderson-password:${SEED_ANDERSON_PASSWORD:}}")
    private String andersonPassword;

    @Value("${app.seed.samy-password:${SEED_SAMY_PASSWORD:}}")
    private String samyPassword;

    public LoadData(UserRepository userRepository, RoleRepository roleRepository,
                    PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(String... args) {
        if (seedDataEnabled) {
            seedUsers();
        }
    }

    private void seedUsers() {
        if (userRepository.count() > 0) {
            log.info("Users already exist, skipping seed data");
            return;
        }

        /* Los dos roles los crea la migracion V3, que corre antes que esto.
           Si no estuvieran —una base a medio migrar— la semilla sigue adelante
           creando las cuentas sin rol en vez de tumbar el arranque: una cuenta
           sin rol se arregla desde la pantalla de administracion, un servicio
           que no arranca no se arregla desde ningun sitio. */
        Set<Role> deAdmin = rolesLlamados(SecurityUtils.ROL_ADMIN, SecurityUtils.ROL_USER);
        Set<Role> deUsuario = rolesLlamados(SecurityUtils.ROL_USER);

        int creadas = 0;
        creadas += crear("Administrador", "admin@ohchurus.com", adminPassword, 1, deAdmin);
        creadas += crear("Usuario Demo", "demo@ohchurus.com", demoPassword, 1, deUsuario);
        creadas += crear("Anderson", "anderson@ohchurus.com", andersonPassword, 28, deAdmin);
        creadas += crear("Samy", "samy@ohchurus.com", samyPassword, 28, deUsuario);
        log.info("Seed data loaded: {} users created (las que no tienen SEED_*_PASSWORD se saltan)", creadas);
    }

    private int crear(String nombre, String correo, String clave, int corte, Set<Role> roles) {
        if (clave == null || clave.isBlank()) {
            log.info("Semilla: {} no se crea porque su clave no esta definida", correo);
            return 0;
        }
        userRepository.save(User.builder()
                .name(nombre)
                .email(correo)
                .password(passwordEncoder.encode(clave))
                .budgetStartDay(corte)
                .active(true)
                .roles(new HashSet<>(roles))
                .build());
        return 1;
    }

    private Set<Role> rolesLlamados(String... nombres) {
        Set<Role> encontrados = new HashSet<>();
        for (String nombre : nombres) {
            roleRepository.findByNameAndActiveTrue(nombre).ifPresentOrElse(
                    encontrados::add,
                    () -> log.warn("La semilla no encontro el rol {}; las cuentas se crean sin el", nombre));
        }
        return encontrados;
    }
}
