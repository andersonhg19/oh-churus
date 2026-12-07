import api from './api';
import { ResultDTO, AuthResponse, LoginRequest, RegisterRequest, ResultUserDTO, Capacidades } from '../types';

const AUTH_BASE = '/AUTH-SERVICE/oh-churus/v1/auth';
const USERS_BASE = '/AUTH-SERVICE/oh-churus/v1/users';

export const authService = {
  login: async (email: string, password: string) => {
    const response = await api.post<ResultDTO<AuthResponse>>(
      `${AUTH_BASE}/login`,
      { email, password } as LoginRequest,
    );
    return response.data;
  },

  register: async (data: RegisterRequest) => {
    const response = await api.post<ResultDTO<AuthResponse>>(
      `${AUTH_BASE}/register`,
      data,
    );
    return response.data;
  },

  getUser: async (id: string) => {
    const response = await api.post<ResultDTO<ResultUserDTO>>(
      `${USERS_BASE}/get/${id}`,
    );
    return response.data;
  },

  updateUser: async (data: Partial<ResultUserDTO>) => {
    const response = await api.post<ResultDTO<ResultUserDTO>>(
      `${USERS_BASE}/save`,
      data,
    );
    return response.data;
  },

  /* ---- Cuentas listas para las tiendas ---------------------------------
     Que deja hacer la instalacion (registro, correo, borrar la cuenta). Sin
     sesion: la pantalla de entrar lo necesita para saber que ofrecer. */
  capacidades: async () => {
    const response = await api.post<ResultDTO<Capacidades>>(`${AUTH_BASE}/capacidades`, {});
    return response.data;
  },

  /** Responde lo mismo exista o no el correo (no delata quien tiene cuenta). */
  olvideMiClave: async (email: string) => {
    const response = await api.post<ResultDTO<null>>(`${AUTH_BASE}/password/forgot`, { email });
    return response.data;
  },

  restablecerClave: async (token: string, password: string) => {
    const response = await api.post<ResultDTO<null>>(`${AUTH_BASE}/password/reset`, { token, password });
    return response.data;
  },

  verificarCorreo: async (token: string) => {
    const response = await api.post<ResultDTO<null>>(`${AUTH_BASE}/email/verify`, { token });
    return response.data;
  },

  /** Manda (otra vez) el enlace para verificar MI correo. */
  enviarVerificacion: async () => {
    const response = await api.post<ResultDTO<null>>(`${USERS_BASE}/email/send-verification`, {});
    return response.data;
  },

  /** Borrar MI cuenta: la contrasena y la palabra BORRAR. Sin id: es la del token. */
  borrarMiCuenta: async (password: string, confirmacion: string) => {
    const response = await api.post<ResultDTO<null>>(`${USERS_BASE}/delete-account`, { password, confirmacion });
    return response.data;
  },
};
