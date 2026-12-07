import api from './api';
import { ResultDTO } from '../types';

const BASE = '/BUDGET-SERVICE/oh-churus/v1/household';

export interface HouseholdInfo {
  householdId: number;
  name: string;
  role: string;
  memberCount: number;
  members: { userId: number; role: string; displayName?: string }[];
}

export interface InvitacionAlHogar {
  invitationId: number;
  householdId: number;
  householdName: string;
  invitedBy?: string | null;
  expiresAt: string;
}

export const householdService = {
  create: async (name: string, userId: string) => {
    const response = await api.post<ResultDTO<any>>(`${BASE}/create`, { name, userId });
    return response.data;
  },

  /* Se invita por correo, no por id: la pantalla pedia el id de fila de la
     base de datos ("Ej: 4") y nadie conoce el suyo, asi que el nucleo
     familiar no se podia usar. El id lo resuelve el backend. */
  inviteByEmail: async (householdId: number, email: string) => {
    const response = await api.post<ResultDTO<any>>(`${BASE}/invite`, { householdId, email });
    return response.data;
  },

  /* Invitar con aceptacion: un codigo para compartir por fuera, y las
     invitaciones que me llegaron por correo. Entrar exige aceptar. */
  crearCodigo: async (householdId: number) => {
    const response = await api.post<ResultDTO<{ code: string; expiresAt: string }>>(
      `${BASE}/invitations/code`, { householdId });
    return response.data;
  },

  misInvitaciones: async () => {
    const response = await api.post<ResultDTO<InvitacionAlHogar[]>>(`${BASE}/invitations/mine`, {});
    return response.data;
  },

  aceptarInvitacion: async (datos: { invitationId?: number; code?: string }) => {
    const response = await api.post<ResultDTO<{ householdId: number }>>(`${BASE}/invitations/accept`, datos);
    return response.data;
  },

  rechazarInvitacion: async (invitationId: number) => {
    const response = await api.post<ResultDTO<null>>(`${BASE}/invitations/decline`, { invitationId });
    return response.data;
  },

  removeMember: async (householdId: number, userId: number) => {
    const response = await api.post<ResultDTO<any>>(`${BASE}/remove-member`, { householdId, userId });
    return response.data;
  },

  getByUser: async (userId: string) => {
    const response = await api.post<ResultDTO<HouseholdInfo[]>>(`${BASE}/by-user`, { userId });
    return response.data;
  },
};
