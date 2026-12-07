package com.ohchurus.auth.dto.output;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class ResultUserDTO {

    private Long id;
    private String name;
    private String email;
    private Integer budgetStartDay;
    private Boolean active;
    private String currency;
    private Integer decimalPlaces;
    /** ¿Verifico su correo? Lo rellena UserMapperImpl a partir de emailVerifiedAt. */
    private Boolean emailVerified;
}
