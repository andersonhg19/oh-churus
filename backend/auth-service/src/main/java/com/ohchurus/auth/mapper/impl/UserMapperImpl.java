package com.ohchurus.auth.mapper.impl;

import com.ohchurus.auth.dto.output.ResultUserDTO;
import com.ohchurus.auth.entity.User;
import com.ohchurus.auth.mapper.UserMapper;
import org.modelmapper.ModelMapper;
import org.springframework.stereotype.Service;

@Service
public class UserMapperImpl implements UserMapper {

    private final ModelMapper modelMapper;

    public UserMapperImpl(ModelMapper modelMapper) {
        this.modelMapper = modelMapper;
        /* emailVerified (si/no) no se copia de emailVerifiedAt (una fecha): ModelMapper
           los empareja por el nombre y falla al convertir. Se calcula abajo. */
        var mapa = modelMapper.typeMap(User.class, ResultUserDTO.class);
        if (mapa != null) mapa.addMappings(m -> m.skip(ResultUserDTO::setEmailVerified));
    }

    @Override
    public ResultUserDTO toResultDTO(User user) {
        if (user == null) return null;
        ResultUserDTO dto = modelMapper.map(user, ResultUserDTO.class);
        dto.setEmailVerified(user.getEmailVerifiedAt() != null);
        return dto;
    }

}
