import React from 'react';
import { render, waitFor, fireEvent } from '@testing-library/react-native';
import { ThemeProvider } from '../../contexts/ThemeContext';
import * as AuthContext from '../../contexts/AuthContext';
import * as AlcanceContext from '../../contexts/AlcanceContext';
import * as ToastContext from '../../contexts/ToastContext';
import PorConfirmarScreen from '../pendientes/PorConfirmarScreen';
import { estadoService } from '../../services/estadoService';
import { dashboardService } from '../../services/dashboardService';
import { scheduledService } from '../../services/scheduledService';

/*
 * Ola 7.13 · la plata por separar en "Por pagar": se ve cuanto queda de cada
 * categoria, quien pone cuanto, y se cambia SOLO este mes (valor, no aplica,
 * deshacer).
 */
jest.mock('@react-navigation/native', () => ({
  useFocusEffect: (cb: () => (() => void) | void) => {
    const { useEffect } = require('react');
    useEffect(() => { const c = cb(); return typeof c === 'function' ? c : undefined; }, [cb]);
  },
  useNavigation: () => ({ navigate: jest.fn(), goBack: jest.fn(), dispatch: jest.fn() }),
  DrawerActions: { openDrawer: () => ({ type: 'OPEN_DRAWER' }) },
}));
jest.mock('react-native-safe-area-context', () => ({ useSafeAreaInsets: () => ({ top: 0, bottom: 0, left: 0, right: 0 }) }));
jest.mock('../../services/estadoService', () => ({ estadoService: { periodo: jest.fn(), historial: jest.fn() } }));
jest.mock('../../services/dashboardService', () => ({ dashboardService: { getPending: jest.fn() } }));
jest.mock('../../services/movementService', () => ({ movementService: { confirmBatch: jest.fn(), reassign: jest.fn(), release: jest.fn() } }));
jest.mock('../../services/scheduledService', () => ({ scheduledService: { ajustarBolsaDelMes: jest.fn(), deshacerBolsaDelMes: jest.fn() } }));

const toast = jest.fn();
jest.spyOn(ToastContext, 'useToast').mockReturnValue({ showToast: toast } as any);
jest.spyOn(AuthContext, 'useAuth').mockReturnValue({
  user: { userId: '3', name: 'Andy', email: 'a@b.com', budgetStartDay: 28 },
  token: 't', loading: false, isAuthenticated: true, esAdmin: false,
  login: jest.fn(), register: jest.fn(), logout: jest.fn(), updateUser: jest.fn(),
} as any);
jest.spyOn(AlcanceContext, 'useAlcance').mockReturnValue({
  alcance: { tipo: 'PERSONA', userId: 3 }, setAlcance: jest.fn(),
  miembros: [{ userId: 3, nombre: 'Andy' }, { userId: 4, nombre: 'Samy' }],
  nombreDe: (id: any) => (String(id) === '3' ? 'Andy' : String(id) === '4' ? 'Samy' : ''),
  etiquetaAlcance: 'Andy', corte: 28, periodo: { inicio: '2026-11-28', fin: '2026-12-27' },
  anterior: jest.fn(), siguiente: jest.fn(), puedeSeguir: true, irAHoy: jest.fn(), recargarMiembros: jest.fn(),
} as any);

const Envoltura: React.FC<{ children: React.ReactNode }> = ({ children }) => <ThemeProvider>{children}</ThemeProvider>;
const nav = () => ({ navigate: jest.fn(), goBack: jest.fn(), replace: jest.fn(), canGoBack: () => false });

const bolsa = (over: object) => ({
  scheduledMovementId: 32, name: 'Mercado refuerzo', date: '2026-12-15', amount: 600000, status: 'PROVISION',
  kind: 'PROVISION', payerUserId: 3, payerName: 'Andy', periodKey: '2026-12-01', baseAmount: 600000, adjusted: false, ...over,
});
const categoria = (over: object) => ({
  categoryId: 38, categoryName: 'Mercado', shared: true, kind: 'EXPENSE', allocated: 1200000, actual: 300000,
  committed: 0, available: 900000, difference: 900000, executionPct: 25, status: 'DENTRO', hasAllocation: true,
  plannedInItems: 1200000, provision: 1200000, provisionLeft: 900000, provisionOver: 0, otherSpending: 300000, byPerson: [],
  items: [bolsa({}), bolsa({ scheduledMovementId: 28, name: 'Mercado principal', payerUserId: 4, payerName: 'Samy', date: '2026-12-01' })],
  ...over,
});
const estado = (categories: object[]) => ({ correct: true, object: {
  scope: 'HOGAR', periodStart: '2026-11-28', periodEnd: '2026-12-27', closed: false, totals: {}, compliance: {},
  categories, pendingCount: 0, incomeByPerson: [], incomeItems: [], responsibilities: [] } });

beforeEach(() => {
  jest.clearAllMocks();
  (dashboardService.getPending as jest.Mock).mockResolvedValue({ correct: true, object: [] });
  (estadoService.periodo as jest.Mock).mockResolvedValue(estado([categoria({})]));
  (scheduledService.ajustarBolsaDelMes as jest.Mock).mockResolvedValue({ correct: true, object: {} });
  (scheduledService.deshacerBolsaDelMes as jest.Mock).mockResolvedValue({ correct: true, object: {} });
});

const pintar = (params?: object) => render(<Envoltura><PorConfirmarScreen navigation={nav()} route={params ? { params } : undefined} /></Envoltura>);

describe('Plata por separar en Por pagar (ola 7.13)', () => {
  it('se ve cuanto queda de la categoria y lo que pone cada uno', async () => {
    const { findByLabelText, getByLabelText } = pintar();
    expect(await findByLabelText(/^Mercado: quedan .*900.000 de .*1.200.000/)).toBeTruthy();
    expect(getByLabelText(/^Mercado refuerzo, pone Andy .*600.000\. Cambiar solo este mes/)).toBeTruthy();
    expect(getByLabelText(/^Mercado principal, pone Samy/)).toBeTruthy();
    expect(estadoService.periodo).toHaveBeenCalledWith(28, '2026-11-28', { tipo: 'HOGAR' });
  });

  it('si se paso, lo dice en rojo: "pasado por"', async () => {
    (estadoService.periodo as jest.Mock).mockResolvedValue(estado([categoria({ provisionLeft: 0, provisionOver: 80000 })]));
    const { findByLabelText } = pintar();
    expect(await findByLabelText(/^Mercado: pasado por .*80.000/)).toBeTruthy();
  });

  it('cambiar el valor solo este mes manda el monto, la clave del mes y el corte', async () => {
    const { findByLabelText, getByLabelText } = pintar();
    fireEvent.press(await findByLabelText(/^Mercado refuerzo, pone Andy/));
    fireEvent.press(getByLabelText('Cambiar el valor de esta plata por separar solo este mes'));
    expect(await findByLabelText(/^Monto .*600.000/)).toBeTruthy();
    fireEvent.press(getByLabelText('Guardar'));
    await waitFor(() => expect(scheduledService.ajustarBolsaDelMes).toHaveBeenCalledWith(32, '2026-12-01', 600000, 28));
  });

  it('"no aplica este mes" la deja en 0 solo este mes', async () => {
    const { findByLabelText, getByLabelText } = pintar();
    fireEvent.press(await findByLabelText(/^Mercado refuerzo, pone Andy/));
    fireEvent.press(getByLabelText(/^No aplica este mes/));
    await waitFor(() => expect(scheduledService.ajustarBolsaDelMes).toHaveBeenCalledWith(32, '2026-12-01', 0, 28));
    expect(toast).toHaveBeenCalledWith('success', 'Mercado refuerzo: no aplica este mes', expect.stringMatching(/solo este mes/i));
  });

  it('lo ajustado dice el valor de siempre y se puede deshacer', async () => {
    (estadoService.periodo as jest.Mock).mockResolvedValue(estado([categoria({ items: [bolsa({ amount: 900000, adjusted: true })] })]));
    const { findByLabelText, getByLabelText } = pintar();
    fireEvent.press(await findByLabelText(/^Mercado refuerzo, pone Andy .*900.000, este mes · de siempre .*600.000/));
    fireEvent.press(getByLabelText('Deshacer el cambio de este mes'));
    await waitFor(() => expect(scheduledService.deshacerBolsaDelMes).toHaveBeenCalledWith(32, '2026-12-01', 28));
  });

  it('en "los míos" solo salen las categorías donde pongo yo; en "de los dos", todas', async () => {
    (estadoService.periodo as jest.Mock).mockResolvedValue(estado([
      categoria({}),
      categoria({ categoryId: 32, categoryName: 'Mascota', provision: 550000, provisionLeft: 550000,
        items: [bolsa({ scheduledMovementId: 29, name: 'Mascotas', payerUserId: 4, payerName: 'Samy' })] }),
    ]));
    const { findByLabelText, queryByLabelText, getByLabelText } = pintar();
    await findByLabelText(/^Mercado: quedan/);
    expect(queryByLabelText(/^Mascota: quedan/)).toBeNull();
    fireEvent.press(getByLabelText('Los de los dos'));
    expect(await findByLabelText(/^Mascota: quedan/)).toBeTruthy();
  });

  it('si el servidor no responde la plata por separar, los pagos se siguen viendo', async () => {
    (estadoService.periodo as jest.Mock).mockRejectedValue(new Error('caido'));
    const { findByText, queryByTestId } = pintar();
    expect(await findByText('No tienes pagos por confirmar en este periodo.')).toBeTruthy();
    expect(queryByTestId('plata-por-separar')).toBeNull();
  });
});
