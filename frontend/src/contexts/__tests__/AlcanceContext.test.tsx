import React from 'react';
import { AppState } from 'react-native';
import { renderHook, act } from '@testing-library/react-native';
import * as AuthContext from '../AuthContext';
import { AlcanceProvider, useAlcance } from '../AlcanceContext';

/*
 * El periodo vigente no se calcula una sola vez: la pestana del celular queda
 * viva varios dias. Al volver a primer plano despues del dia de corte, quien
 * estaba en el periodo vigente pasa al nuevo; quien estaba revisando otro
 * periodo se queda donde estaba.
 */
jest.mock('../../services/householdService', () => ({
  householdService: { getByUser: jest.fn().mockResolvedValue({ correct: true, object: [] }) },
}));

jest.spyOn(AuthContext, 'useAuth').mockReturnValue({
  user: { userId: '3', name: 'Ana', email: 'ana@ejemplo.invalid', budgetStartDay: 28 },
} as any);

const envoltura: React.FC<{ children: React.ReactNode }> = ({ children }) => <AlcanceProvider>{children}</AlcanceProvider>;

describe('AlcanceContext: el periodo vigente sigue a la fecha', () => {
  let alVolver: (estado: string) => void = () => {};

  beforeEach(() => {
    jest.useFakeTimers();
    jest.spyOn(AppState, 'addEventListener').mockImplementation(((_: string, fn: (estado: string) => void) => {
      alVolver = fn;
      return { remove: jest.fn() };
    }) as any);
  });
  afterEach(() => { jest.useRealTimers(); });

  it('al volver a primer plano despues del corte pasa al periodo nuevo', async () => {
    jest.setSystemTime(new Date(2026, 10, 27, 20, 0, 0)); // 27 de noviembre: periodo 28-oct a 27-nov
    const { result } = renderHook(() => useAlcance(), { wrapper: envoltura });
    await act(async () => {});
    expect(result.current.periodo.inicio).toBe('2026-10-28');

    jest.setSystemTime(new Date(2026, 10, 28, 8, 0, 0)); // amanece el 28: ya corre el periodo siguiente
    await act(async () => { alVolver('active'); });
    expect(result.current.periodo).toEqual({ inicio: '2026-11-28', fin: '2026-12-27' });
  });

  it('si estaba revisando otro periodo a proposito, no lo mueve', async () => {
    jest.setSystemTime(new Date(2026, 10, 27, 20, 0, 0));
    const { result } = renderHook(() => useAlcance(), { wrapper: envoltura });
    await act(async () => {});
    act(() => { result.current.anterior(); });
    expect(result.current.periodo.inicio).toBe('2026-09-28');

    jest.setSystemTime(new Date(2026, 10, 28, 8, 0, 0));
    await act(async () => { alVolver('active'); });
    expect(result.current.periodo.inicio).toBe('2026-09-28');
    /* ...y "ir a hoy" ya lleva al periodo nuevo. */
    act(() => { result.current.irAHoy(); });
    expect(result.current.periodo.inicio).toBe('2026-11-28');
  });

  it('volver a primer plano el mismo dia no cambia nada', async () => {
    jest.setSystemTime(new Date(2026, 10, 27, 20, 0, 0));
    const { result } = renderHook(() => useAlcance(), { wrapper: envoltura });
    await act(async () => {});
    await act(async () => { alVolver('background'); alVolver('active'); });
    expect(result.current.periodo.inicio).toBe('2026-10-28');
  });
});
