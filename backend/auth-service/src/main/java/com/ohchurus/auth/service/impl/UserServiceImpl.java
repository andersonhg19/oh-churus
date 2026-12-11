package com.ohchurus.auth.service.impl;

import com.ohchurus.auth.dto.input.UserFilterDTO;
import com.ohchurus.auth.dto.input.UserRegisterDTO;
import com.ohchurus.auth.dto.input.UserSaveDTO;
import com.ohchurus.auth.dto.output.ResultDTO;
import com.ohchurus.auth.dto.output.ResultUserDTO;
import com.ohchurus.auth.entity.User;
import com.ohchurus.auth.mapper.UserMapper;
import com.ohchurus.auth.repository.UserRepository;
import com.ohchurus.auth.service.UserService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Slf4j
@Service
@Transactional
public class UserServiceImpl implements UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final UserMapper userMapper;

    /** Version de la politica de privacidad que acepta quien se registra hoy. */
    @org.springframework.beans.factory.annotation.Value("${app.privacidad.version:1.0}")
    private String versionDePrivacidad = "1.0";

    public UserServiceImpl(UserRepository userRepository,
                           PasswordEncoder passwordEncoder,
                           UserMapper userMapper) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.userMapper = userMapper;
    }

    /**
     * Alta publica. No delega en saveAndUpdate a proposito: ese metodo decide
     * entre crear y actualizar mirando si viene "id", y por esa puerta se podia
     * secuestrar la cuenta de cualquiera sin estar autenticado. Aqui no hay
     * decision posible: siempre crea.
     */
    /** ¿El id es el del usuario autenticado? Sin sesion, siempre no. */
    private boolean esYo(Long id) {
        Long yo = com.ohchurus.auth.util.SecurityUtils.getAuthenticatedUserId();
        return yo != null && yo.equals(id);
    }

    @Override
    public ResultDTO register(UserRegisterDTO dto) {
        try {
            UserSaveDTO alta = new UserSaveDTO();
            alta.setName(dto.getName());
            alta.setEmail(dto.getEmail());
            alta.setPassword(dto.getPassword());
            alta.setBudgetStartDay(dto.getBudgetStartDay());
            return createUser(alta, Boolean.TRUE.equals(dto.getAceptaPrivacidad()));
        } catch (Exception e) {
            log.error("Error registering user: {}", e.getMessage(), e);
            return new ResultDTO(false, "No se pudo guardar el usuario", 500);
        }
    }

    @Override
    public ResultDTO saveAndUpdate(UserSaveDTO dto) {
        try {
            /* /v1/users/save solo EDITA tu propia cuenta. Antes, sin "id",
               creaba cuentas: cualquier usuario con token, sin rol alguno,
               daba de alta a quien quisiera (QA M3). Las altas van por
               /v1/auth/register o, para un administrador, /v1/admin/users/save. */
            if (dto.getId() == null) {
                return new ResultDTO(false,
                        "Las cuentas nuevas se crean desde el registro o desde Administración", 403);
            }
            return updateUser(dto);
        } catch (Exception e) {
            log.error("Error saving user: {}", e.getMessage(), e);
            return new ResultDTO(false, "No se pudo guardar el usuario", 500);
        }
    }

    private ResultDTO createUser(UserSaveDTO dto, boolean aceptaPrivacidad) {
        /* Ley 1581: sin autorizacion expresa no se tratan datos. El DTO ya lo
           exige con @AssertTrue; esto es la segunda llave por si alguien
           llama al servicio sin pasar por el controller. */
        if (!aceptaPrivacidad) {
            return new ResultDTO(false, "Debes aceptar la política de privacidad", 400);
        }
        if (dto.getPassword() == null || dto.getPassword().isBlank()) {
            return new ResultDTO(false, "La contraseña es obligatoria", 101);
        }

        if (userRepository.existsByEmailAndActiveTrue(dto.getEmail())) {
            /* No hay forma de rechazar un correo repetido sin revelar que
               existe (sin verificacion por correo); al menos el mensaje no lo
               grita y lleva a iniciar sesion. */
            return new ResultDTO(false,
                    "No se pudo crear la cuenta con ese correo. Si ya tienes una, inicia sesión.", 102);
        }

        User user = User.builder()
                .name(dto.getName())
                .email(dto.getEmail())
                .password(passwordEncoder.encode(dto.getPassword()))
                .budgetStartDay(dto.getBudgetStartDay() != null ? dto.getBudgetStartDay() : 1)
                .active(true)
                .privacyAcceptedAt(java.time.LocalDateTime.now())
                .privacyVersion(versionDePrivacidad)
                .build();

        User saved = userRepository.save(user);
        log.info("User created: {}", saved.getId());
        return new ResultDTO(userMapper.toResultDTO(saved));
    }

    private ResultDTO updateUser(UserSaveDTO dto) {
        /* Editar la cuenta de otro no es una operacion que exista en esta app.
           Se responde "no encontrado" y no "no puedes", para no confirmar que
           ese id existe. */
        if (!esYo(dto.getId())) {
            return new ResultDTO(false, "Usuario no encontrado", 103);
        }
        Optional<User> existing = userRepository.findByIdAndActiveTrue(dto.getId());
        if (existing.isEmpty()) {
            return new ResultDTO(false, "Usuario no encontrado", 103);
        }

        if (userRepository.existsByEmailAndActiveTrueAndIdNot(dto.getEmail(), dto.getId())) {
            return new ResultDTO(false, "Ese correo no está disponible", 102);
        }

        User user = existing.get();

        /* Cambiar la contrasena exige la actual (QA A3). Se comprueba ANTES de
           tocar nada para no guardar a medias el resto de cambios. */
        boolean cambiaClave = dto.getPassword() != null && !dto.getPassword().isBlank();
        if (cambiaClave && (dto.getCurrentPassword() == null || dto.getCurrentPassword().isEmpty()
                || !passwordEncoder.matches(dto.getCurrentPassword(), user.getPassword()))) {
            log.warn("Cambio de contrasena rechazado: la actual no coincide (usuario {})", user.getId());
            return new ResultDTO(false, "La contraseña actual no es correcta", 400);
        }

        user.setName(dto.getName());
        /* Un correo nuevo no esta verificado, aunque el viejo lo estuviera. */
        if (dto.getEmail() != null && !dto.getEmail().equalsIgnoreCase(user.getEmail())) {
            user.setEmailVerifiedAt(null);
        }
        user.setEmail(dto.getEmail());

        if (dto.getBudgetStartDay() != null) {
            user.setBudgetStartDay(dto.getBudgetStartDay());
        }

        /* Nulo es "no lo mandaste", no "borralo". La pantalla de periodo envia
           solo el dia de corte, y sin esta distincion cada guardado desde ahi
           le borraria a la persona la moneda que habia elegido. */
        if (dto.getCurrency() != null && !dto.getCurrency().isBlank()) {
            user.setCurrency(dto.getCurrency().trim().toUpperCase());
        }
        if (dto.getDecimalPlaces() != null) {
            user.setDecimalPlaces(dto.getDecimalPlaces());
        }

        if (cambiaClave) {
            user.setPassword(passwordEncoder.encode(dto.getPassword()));
            /* Con la clave nueva, las sesiones abiertas con la vieja (tambien
               esta) dejan de valer: si alguien te la robo, queda fuera. */
            user.revocarSesiones();
        }

        User saved = userRepository.save(user);
        log.info("User updated: {}", saved.getEmail());
        return new ResultDTO(userMapper.toResultDTO(saved));
    }

    @Override
    @Transactional(readOnly = true)
    public ResultDTO getById(Long id) {
        /* Solo tu propia cuenta. Antes cualquier autenticado leia la ficha de
           cualquiera probando ids consecutivos: nombre y correo de todos.
           La comprobacion era correcta pero se hacia dos veces, y la primera
           llamaba a equals() sobre el resultado de getAuthenticatedUserId(),
           que devuelve null cuando no hay sesion: un NullPointerException
           esperando a que alguien llegase aqui sin token. esYo() ya trata el
           null como "no", que es lo que hay que hacer con la ausencia de dato.
           Un administrador que quiera ver la ficha de otro usa /v1/admin. */
        if (!esYo(id)) {
            return new ResultDTO(false, "Usuario no encontrado", 103);
        }
        Optional<User> user = userRepository.findByIdAndActiveTrue(id);
        if (user.isEmpty()) {
            return new ResultDTO(false, "Usuario no encontrado", 103);
        }
        return new ResultDTO(userMapper.toResultDTO(user.get()));
    }

    @Override
    @Transactional(readOnly = true)
    public ResultDTO getAll(UserFilterDTO filter) {
        /*
         * ESTO NO ES UN DIRECTORIO ABIERTO.
         *
         * Cualquier autenticado podia listar a TODOS los usuarios de la
         * plataforma con nombre y correo, y de paso con un LIKE: buscar "a"
         * los sacaba a todos.
         *
         * Se usa para UNA cosa legitima: invitar al nucleo familiar por correo
         * (budget-service pregunta por un correo concreto). Ese caso necesita
         * conocer el correo de antemano, que es exactamente el permiso social
         * que da una invitacion. Asi que:
         *   · sin correo en el filtro -> solo te devuelves a ti mismo,
         *   · con correo -> coincidencia EXACTA, nunca parcial.
         * Se pierde el listado libre, que no lo usaba ninguna pantalla.
         */
        String correoBuscado = filter.getEmail() == null ? null : filter.getEmail().trim();
        Pageable pageable = PageRequest.of(filter.getPage(), filter.getSize(), Sort.by("name").ascending());

        Page<User> page;
        if (correoBuscado == null || correoBuscado.isEmpty()) {
            Long yo = com.ohchurus.auth.util.SecurityUtils.getAuthenticatedUserId();
            List<User> soloYo = (yo == null)
                    ? List.of()
                    : userRepository.findByIdAndActiveTrue(yo).map(List::of).orElse(List.of());
            page = new org.springframework.data.domain.PageImpl<>(soloYo, pageable, soloYo.size());
        } else {
            List<User> exacto = userRepository.findByEmailAndActiveTrue(correoBuscado)
                    .map(List::of).orElse(List.of());
            page = new org.springframework.data.domain.PageImpl<>(exacto, pageable, exacto.size());
        }

        List<ResultUserDTO> list = page.getContent().stream()
                .map(userMapper::toResultDTO)
                .collect(Collectors.toList());

        Map<String, Object> response = new HashMap<>();
        response.put("page", page.getNumber());
        response.put("size", page.getSize());
        response.put("totalPage", page.getTotalPages());
        response.put("totalElements", page.getTotalElements());
        response.put("list", list);

        return new ResultDTO(response);
    }

    @Override
    public ResultDTO delete(Long id) {
        /* Darse de baja es cosa de uno. Sin esta comprobacion, cualquier
           usuario autenticado desactivaba la cuenta de otro con solo su id, y
           el dueno se quedaba sin poder entrar sin saber por que. */
        if (!esYo(id)) {
            return new ResultDTO(false, "Usuario no encontrado", 103);
        }
        Optional<User> user = userRepository.findByIdAndActiveTrue(id);
        if (user.isEmpty()) {
            return new ResultDTO(false, "Usuario no encontrado", 103);
        }

        User entity = user.get();
        entity.setActive(false);
        userRepository.save(entity);
        log.info("User deleted (soft): {}", entity.getEmail());
        return new ResultDTO(true, "User deleted successfully", 0);
    }
}
