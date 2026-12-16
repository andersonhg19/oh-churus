import React from 'react';
import { render, fireEvent, waitFor } from '@testing-library/react-native';
import { ThemeProvider } from '../../contexts/ThemeContext';
import * as AuthContext from '../../contexts/AuthContext';
import * as AlcanceContext from '../../contexts/AlcanceContext';
import * as ToastContext from '../../contexts/ToastContext';
import MovimientosScreen from '../movimientos/MovimientosScreen';
import DeudasScreen from '../deudas/DeudasScreen';
import { estadoService } from '../../services/estadoService';
import { movementService } from '../../services/movementService';
import { categoryService } from '../../services/categoryService';
import { deudaService } from '../../services/deudaService';

/*
 * "Hice un pago de la tarjeta y no veo ningún registro." El pago se ve en
 * Movimientos (por fecha) y en el historial de la tarjeta en Deudas, pero NO
 * es un gasto: la compra con la tarjeta ya contó cuando se hizo. Así que no
 * suma en ningún total.
 */
const mockNavegar = jest.fn();
jest.mock('@react-navigation/native', () => ({
  useFocusEffect: (cb: () => (() => void) | void) => {
    const { useEffect } = require('react');
    useEffect(() => { const c = cb(); return typeof c === 'function' ? c : undefined; }, [cb]);
  },
  useNavigation: () => ({ navigate: mockNavegar, goBack: jest.fn(), dispatch: jest.fn() }),
  DrawerActions: { openDrawer: () => ({ type: 'OPEN_DRAWER' }) },
}));
jest.mock('react-native-safe-area-context', () => ({ useSafeAreaInsets: () => ({ top: 0, bottom: 0, left: 0, right: 0 }) }));
jest.mock('../../services/estadoService', () => ({ estadoService: { periodo: jest.fn(), historial: jest.fn() } }));
jest.mock('../../services/movementService', () => ({ movementService: { getAll: jest.fn() } }));
jest.mock('../../services/categoryService', () => ({ categoryService: { getAll: jest.fn() } }));
jest.mock('../../services/scheduledService', () => ({ scheduledService: { save: jest.fn() } }));
jest.mock('../../services/deudaService', () => ({
  deudaService: { todas: jest.fn(), misTarjetas: jest.fn(), pagosDeTarjeta: jest.fn(), pagarTarjeta: jest.fn() },
}));

jest.spyOn(ToastContext, 'useToast').mockReturnValue({ showToast: jest.fn() } as any);
jest.spyOn(AuthContext, 'useAuth').mockReturnValue({
  user: { userId: '3', name: 'Andy', email: 'a@b.com', budgetStartDay: 28 },
  token: 't', loading: false, isAuthenticated: true, esAdmin: false,
  login: jest.fn(), register: jest.fn(), logout: jest.fn(), updateUser: jest.fn(),
} as any);
const alcanceBase = {
  alcance: { tipo: 'HOGAR' }, setAlcance: jest.fn(),
  miembros: [{ userId: 3, nombre: 'Andy' }, { userId: 4, nombre: 'Samy' }],
  nombreDe: (id: any) => (String(id) === '3' ? 'Andy' : String(id) === '4' ? 'Samy' : ''),
  etiquetaAlcance: 'Hogar', corte: 28, periodo: { inicio: '2026-10-28', fin: '2026-11-27' },
  anterior: jest.fn(), siguiente: jest.fn(), puedeSeguir: true, irAHoy: jest.fn(), recargarMiembros: jest.fn(),
};
const espiaAlcance = jest.spyOn(AlcanceContext, 'useAlcance').mockReturnValue(alcanceBase as any);

const Envoltura: React.FC<{ children: React.ReactNode }> = ({ children }) => <ThemeProvider>{children}</ThemeProvider>;
const nav = () => ({ navigate: mockNavegar, goBack: jest.fn() });

const NU = { id: 7, name: 'Nu', color: '#820AD1', mine: true, owed: 0, dueNow: 0, upcoming: 0, purchases: [], userId: 3 };
/* La compra con la Nu (ya es gasto del 2 nov) y el pago de la Nu del 5 nov. */
const compra = {
  id: '1', userId: '3', categoryId: '27', categoryName: 'Mercado', categoryType: 'EXPENSE', amount: 300000,
  description: 'Mercado del mes', date: '2026-11-02', confirmed: true, shared: true, cardId: 7,
};
const pagoNu = { id: 50, cardId: 7, cardName: 'Nu', cardColor: '#820AD1', amount: 300000, date: '2026-11-05' };

beforeEach(() => {
  jest.clearAllMocks();
  espiaAlcance.mockReturnValue(alcanceBase as any);
  (estadoService.periodo as jest.Mock).mockResolvedValue({ correct: true, object: { categories: [] } });
  (movementService.getAll as jest.Mock).mockResolvedValue({ correct: true, object: { list: [compra] } });
  (categoryService.getAll as jest.Mock).mockResolvedValue({ correct: true, object: { list: [
    { id: '27', name: 'Mercado', type: 'EXPENSE', householdId: 1, active: true },
  ] } });
  (deudaService.misTarjetas as jest.Mock).mockResolvedValue({ correct: true, object: [NU] });
  (deudaService.pagosDeTarjeta as jest.Mock).mockResolvedValue({ correct: true, object: [pagoNu] });
});

describe('Movimientos: el pago de la tarjeta se ve, pero no suma', () => {
  it('en "Todos" sale la fila "Pago a Nu" y lo que salió sigue siendo solo la compra', async () => {
    const { findByLabelText, getByLabelText, getByText, getAllByText, queryByText } = render(<Envoltura><MovimientosScreen navigation={nav()} /></Envoltura>);
    fireEvent.press(await findByLabelText('Ver todos los movimientos'));
    const fila = await findByLabelText(/^Pago a Nu, \$300\.000\. No suma: las compras con la tarjeta ya contaron/);
    expect(getByText('Pago de tarjeta · no suma: las compras ya contaron')).toBeTruthy();
    /* Si el pago sumara, saldría −$600.000: la compra contada dos veces. */
    expect(queryByText('−$600.000')).toBeNull();
    /* −$300.000 sale tres veces, todas por la compra: lo que salió en el
       periodo, el neto del 2 nov y la fila de la compra. El 5 nov, el día del
       pago, no tiene neto, y la fila del pago va sin signo. */
    expect(getAllByText('−$300.000')).toHaveLength(3);
    expect(getByLabelText(/^Mercado del mes, Mercado, /)).toBeTruthy();
    fireEvent.press(fila);
    expect(mockNavegar).toHaveBeenCalledWith('Deudas');
    expect(deudaService.pagosDeTarjeta).toHaveBeenCalledWith({ startDate: '2026-10-28', endDate: '2026-11-27' });
  });

  it('en Gastos el total no cambia; el pago solo aparece en la vista por fecha', async () => {
    const { findByLabelText, getAllByText, queryByLabelText } = render(<Envoltura><MovimientosScreen navigation={nav()} /></Envoltura>);
    await findByLabelText(/^Mercado: \$300\.000 pagado/);
    expect(queryByLabelText(/^Pago a Nu/)).toBeNull();
    fireEvent.press(await findByLabelText('Ver la lista por fecha'));
    expect(await findByLabelText(/^Pago a Nu/)).toBeTruthy();
    /* El total de Gastos y el de su categoría siguen en $300.000. */
    expect(getAllByText('$300.000').length).toBeGreaterThan(0);
  });

  it('no sale en Ingresos ni viendo a la otra persona (los pagos son de quien los hizo)', async () => {
    const r1 = render(<Envoltura><MovimientosScreen navigation={nav()} route={{ params: { tipo: 'INCOME', vista: 'FECHA' } }} /></Envoltura>);
    await waitFor(() => expect(deudaService.pagosDeTarjeta).toHaveBeenCalled());
    expect(r1.queryByLabelText(/^Pago a Nu/)).toBeNull();
    r1.unmount();

    espiaAlcance.mockReturnValue({ ...alcanceBase, alcance: { tipo: 'PERSONA', userId: 4 } } as any);
    const r2 = render(<Envoltura><MovimientosScreen navigation={nav()} route={{ params: { tipo: 'TODOS' } }} /></Envoltura>);
    await waitFor(() => expect(r2.getByText('Entró · salió en el periodo')).toBeTruthy());
    expect(r2.queryByLabelText(/^Pago a Nu/)).toBeNull();
  });

  it('si los pagos no llegan, Movimientos se ve igual', async () => {
    (deudaService.pagosDeTarjeta as jest.Mock).mockRejectedValue(new Error('sin red'));
    const { findByLabelText, queryByLabelText } = render(<Envoltura><MovimientosScreen navigation={nav()} route={{ params: { tipo: 'TODOS' } }} /></Envoltura>);
    expect(await findByLabelText(/^Mercado del mes, Mercado, /)).toBeTruthy();
    expect(queryByLabelText(/^Pago a Nu/)).toBeNull();
  });
});

describe('Deudas: el historial de pagos de cada tarjeta', () => {
  const deudas = {
    totalOwed: 200000, owedOnCards: 200000, owedInInstallments: 0, monthlyInstallments: 0, loans: [],
    cards: [
      { ...NU, owed: 200000, dueNow: 200000, lastPaymentAmount: 300000, lastPaymentDate: '2026-11-05' },
      { id: 8, name: 'Master', userId: 4, ownerName: 'Samy', mine: false, owed: 0, dueNow: 0, upcoming: 0, purchases: [] },
    ],
  };

  it('al abrir la tarjeta se ven sus pagos, el más reciente primero, y lo que se debe no cambia', async () => {
    (deudaService.todas as jest.Mock).mockResolvedValue({ correct: true, object: deudas });
    (deudaService.pagosDeTarjeta as jest.Mock).mockResolvedValue({ correct: true, object: [
      pagoNu, { id: 40, cardId: 7, cardName: 'Nu', amount: 150000, date: '2026-10-05' },
    ] });
    const { findByLabelText, getAllByLabelText, getByText, queryByText } = render(<Envoltura><DeudasScreen navigation={nav()} /></Envoltura>);
    expect(await findByLabelText(/^Deben \$200\.000/)).toBeTruthy();
    expect(getByText(/Último pago: \$300\.000 el 5 nov/)).toBeTruthy();
    expect(queryByText('Pagos')).toBeNull();
    fireEvent.press(await findByLabelText(/^Tarjeta Nu: se debe \$200\.000\. Ver las compras y los pagos$/));
    expect(getByText('Pagos')).toBeTruthy();
    const pagos = getAllByLabelText(/^Pago a Nu: /).map((p) => String(p.props.accessibilityLabel));
    expect(pagos[0]).toMatch(/^Pago a Nu: \$300\.000 el 5 nov/);
    expect(pagos[1]).toMatch(/^Pago a Nu: \$150\.000 el 5 oct/);
    expect(deudaService.pagosDeTarjeta).toHaveBeenCalledWith();
  });

  it('la tarjeta de la pareja no muestra pagos', async () => {
    (deudaService.todas as jest.Mock).mockResolvedValue({ correct: true, object: deudas });
    const { findByLabelText, queryByText } = render(<Envoltura><DeudasScreen navigation={nav()} /></Envoltura>);
    fireEvent.press(await findByLabelText(/^Tarjeta Master de Samy/));
    expect(queryByText('Pagos')).toBeNull();
  });
});
