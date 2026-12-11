import fs from 'fs';
import path from 'path';
import React from 'react';
import { Alert } from 'react-native';
import { render, waitFor, fireEvent } from '@testing-library/react-native';
import { ThemeProvider } from '../../contexts/ThemeContext';
import * as AuthContext from '../../contexts/AuthContext';
import * as AlcanceContext from '../../contexts/AlcanceContext';
import AnotarScreen from '../anotar/AnotarScreen';
import { estadoService } from '../../services/estadoService';
import { movementService } from '../../services/movementService';
import { categoryService } from '../../services/categoryService';
import { deudaService } from '../../services/deudaService';
import { confirmarUltimaAlerta } from '../../test-utils';

/*
 * EDITAR ES LA MISMA PANTALLA QUE ANOTAR.
 *
 * Crear un gasto usaba la pantalla de Anotar (cabecera de color, teclado
 * propio, hojas inferiores) y editarlo abria otro formulario, el "clasico",
 * con otro diseno. Ahora editar, crear y el sub-gasto son AnotarScreen; estas
 * pruebas cuidan que la edicion no haya perdido nada de lo que hacia el
 * formulario clasico.
 */

jest.mock('react-native-safe-area-context', () => ({ useSafeAreaInsets: () => ({ top: 0, bottom: 0, left: 0, right: 0 }) }));
jest.mock('../../services/estadoService', () => ({ estadoService: { periodo: jest.fn(), historial: jest.fn() } }));
jest.mock('../../services/movementService', () => ({ movementService: { save: jest.fn(), delete: jest.fn() } }));
jest.mock('../../services/categoryService', () => ({ categoryService: { getAll: jest.fn() } }));
jest.mock('../../services/deudaService', () => ({ deudaService: { todas: jest.fn(), misTarjetas: jest.fn() } }));

const showToast = (globalThis as any).__mockShowToast as jest.Mock;

jest.spyOn(Alert, 'alert');
jest.spyOn(AuthContext, 'useAuth').mockReturnValue({
  user: { userId: '3', name: 'Andy', email: 'a@b.com', budgetStartDay: 1 },
  token: 't', loading: false, isAuthenticated: true, esAdmin: false,
  login: jest.fn(), register: jest.fn(), logout: jest.fn(), updateUser: jest.fn(),
} as any);
jest.spyOn(AlcanceContext, 'useAlcance').mockReturnValue({
  alcance: { tipo: 'HOGAR' }, setAlcance: jest.fn(), miembros: [], nombreDe: () => '',
  etiquetaAlcance: 'Hogar', corte: 1, periodo: { inicio: '2026-11-01', fin: '2026-11-30' },
  anterior: jest.fn(), siguiente: jest.fn(), puedeSeguir: true, irAHoy: jest.fn(), recargarMiembros: jest.fn(),
} as any);

const Envoltura: React.FC<{ children: React.ReactNode }> = ({ children }) => <ThemeProvider>{children}</ThemeProvider>;
const nav = () => ({ navigate: jest.fn(), goBack: jest.fn(), replace: jest.fn(), dispatch: jest.fn() });
const teclear = (getByLabelText: any, teclas: string[]) => teclas.forEach((t) => fireEvent.press(getByLabelText(t)));

const TARJETA = { id: 7, name: 'Tarjeta de Crédito Nu', mine: true, owed: 0, dueNow: 0, upcoming: 0, purchases: [], userId: 3 };

/* Un gasto ya anotado, por pagar, con nota. Los montos son inventados. */
const gasto = (extra: object = {}) => ({
  id: 'm9', userId: '3', categoryId: '27', categoryName: 'Casa', categoryType: 'EXPENSE', amount: 45000,
  date: '2026-11-03', description: 'mercado de la semana', confirmed: false, ...extra,
});

beforeEach(() => {
  jest.clearAllMocks();
  (estadoService.periodo as jest.Mock).mockResolvedValue({ correct: true, object: { categories: [
    { categoryId: 2, categoryName: 'Ahorro viaje', kind: 'SAVING', balance: 900000 },
  ] } });
  (deudaService.misTarjetas as jest.Mock).mockResolvedValue({ correct: true, object: [TARJETA] });
  (categoryService.getAll as jest.Mock).mockResolvedValue({ correct: true, object: { list: [
    { id: '27', name: 'Casa', type: 'EXPENSE', householdId: 1, active: true },
    { id: '42', name: 'Delivery', type: 'EXPENSE', householdId: 1, active: true },
    { id: '50', name: 'Salario', type: 'INCOME', active: true },
  ] } });
  (movementService.save as jest.Mock).mockResolvedValue({ correct: true, object: {} });
  (movementService.delete as jest.Mock).mockResolvedValue({ correct: true });
});

describe('Editar un movimiento abre la misma pantalla que anotarlo', () => {
  it('Movimientos, Por confirmar y el detalle de una categoría abren Anotar, y el formulario clásico ya no existe', () => {
    const raiz = path.join(__dirname, '..', '..');
    const leer = (r: string) => fs.readFileSync(path.join(raiz, r), 'utf8');
    expect(leer('screens/movimientos/MovimientosScreen.tsx')).toContain("navigate('Anotar', { movement: m })");
    expect(leer('screens/pendientes/PorConfirmarScreen.tsx')).toContain("navigate('Anotar', { movement: p })");
    expect(leer('screens/pendientes/PorConfirmarScreen.tsx')).toContain("navigate('Anotar', { parentMovement: p })");
    expect(leer('screens/summary/CategoryDrillDownScreen.tsx')).toContain("navigate('Anotar', { movement: item })");
    expect(leer('navigation/AppNavigator.tsx')).not.toContain('MovementFormModal');
    expect(fs.existsSync(path.join(raiz, 'screens/movements/MovementFormScreen.tsx'))).toBe(false);
  });

  it('precarga el monto, la categoría, la fecha, la nota y si está por pagar', async () => {
    const { findByLabelText, getByLabelText, getByText } = render(
      <Envoltura><AnotarScreen navigation={nav()} route={{ params: { movement: gasto() } } as any} /></Envoltura>);
    expect(await findByLabelText('Categoría Casa. Cambiar la categoría')).toBeTruthy();
    expect(getByText('45.000')).toBeTruthy();
    expect(getByLabelText('Nota del movimiento').props.value).toBe('mercado de la semana');
    expect(getByLabelText('Fecha 03/11. Cambiar la fecha')).toBeTruthy();
    expect(getByLabelText('Por pagar').props.accessibilityState).toEqual(expect.objectContaining({ selected: true }));
    expect(getByText('Editar gasto')).toBeTruthy();
    expect(getByLabelText(/^Eliminar el movimiento mercado de la semana$/)).toBeTruthy();
  });

  it('guardar actualiza ESE movimiento (con su id), no crea otro', async () => {
    const navegacion = nav();
    const { findByLabelText, getByLabelText } = render(
      <Envoltura><AnotarScreen navigation={navegacion} route={{ params: { movement: gasto() } } as any} /></Envoltura>);
    await findByLabelText('Categoría Casa. Cambiar la categoría');
    teclear(getByLabelText, ['borrar el último dígito', 'borrar el último dígito', '2', '0']);
    fireEvent.changeText(getByLabelText('Nota del movimiento'), 'mercado y aseo');
    fireEvent.press(getByLabelText(/^Guardar/));
    await waitFor(() => expect(movementService.save).toHaveBeenCalledTimes(1));
    const datos = (movementService.save as jest.Mock).mock.calls[0][0];
    expect(datos).toEqual(expect.objectContaining({
      id: 'm9', categoryId: '27', amount: 45020, date: '2026-11-03', description: 'mercado y aseo', confirmed: false,
      fundedFromCategoryId: 0, cardId: 0,
    }));
    expect(datos).not.toHaveProperty('installments');
    expect(showToast).toHaveBeenCalledWith('success', 'Actualizado', expect.any(String));
    expect(navegacion.goBack).toHaveBeenCalled();
  });

  it('crear con la misma pantalla no manda id', async () => {
    const { findByLabelText, getByLabelText } = render(
      <Envoltura><AnotarScreen navigation={nav()} route={{ params: { tipo: 'EXPENSE', categoriaId: '27' } }} /></Envoltura>);
    await findByLabelText(/Categoría Casa/);
    teclear(getByLabelText, ['5', 'tres ceros']);
    fireEvent.press(getByLabelText(/^Anotar/));
    await waitFor(() => expect(movementService.save).toHaveBeenCalledTimes(1));
    expect((movementService.save as jest.Mock).mock.calls[0][0]).not.toHaveProperty('id');
  });

  it('se puede cambiar la categoría, también a una de ingreso', async () => {
    const { findByLabelText, getByLabelText } = render(
      <Envoltura><AnotarScreen navigation={nav()} route={{ params: { movement: gasto() } } as any} /></Envoltura>);
    await findByLabelText('Categoría Casa. Cambiar la categoría');
    fireEvent.press(getByLabelText('Editar gasto. Cambiar a ingreso'));
    fireEvent.press(getByLabelText('Elegir la categoría'));
    fireEvent.press(getByLabelText('Categoría Salario'));
    fireEvent.press(getByLabelText(/^Guardar/));
    await waitFor(() => expect(movementService.save).toHaveBeenCalledWith(expect.objectContaining({ id: 'm9', categoryId: '50' })));
  });

  it.each([
    ['con el ahorro', { fundedFromCategoryId: 2, confirmed: true }],
    ['con tarjeta', { cardId: 7, confirmed: true }],
  ])('pasar a ingreso un gasto pagado %s le quita el medio de pago (si no, el servidor lo rechaza)', async (_c, extra) => {
    const { findByLabelText, getByLabelText } = render(
      <Envoltura><AnotarScreen navigation={nav()} route={{ params: { movement: gasto(extra) } } as any} /></Envoltura>);
    await findByLabelText('Categoría Casa. Cambiar la categoría');
    fireEvent.press(getByLabelText('Editar gasto. Cambiar a ingreso'));
    fireEvent.press(getByLabelText('Elegir la categoría'));
    fireEvent.press(getByLabelText('Categoría Salario'));
    fireEvent.press(getByLabelText(/^Guardar/));
    await waitFor(() => expect(movementService.save).toHaveBeenCalledWith(expect.objectContaining({
      id: 'm9', categoryId: '50', fundedFromCategoryId: 0, cardId: 0,
    })));
  });

  it('una compra con la tarjeta de la pareja (que no está en mi lista) no pierde la tarjeta al guardar', async () => {
    const { findByLabelText, getByLabelText } = render(
      <Envoltura><AnotarScreen navigation={nav()} route={{ params: { movement: gasto({ cardId: 99, confirmed: true }) } } as any} /></Envoltura>);
    expect(await findByLabelText('Pagado con Con tarjeta. Cambiar')).toBeTruthy();
    fireEvent.press(getByLabelText(/^Guardar/));
    await waitFor(() => expect(movementService.save).toHaveBeenCalledWith(expect.objectContaining({ cardId: 99, fundedFromCategoryId: 0 })));
  });

  it('quitar el ahorro manda 0 ("ya no"), como hacía el formulario clásico', async () => {
    const { findByLabelText, getByLabelText } = render(
      <Envoltura><AnotarScreen navigation={nav()} route={{ params: { movement: gasto({ fundedFromCategoryId: 2, confirmed: true }) } } as any} /></Envoltura>);
    fireEvent.press(await findByLabelText('Pagado con Del Ahorro viaje. Cambiar'));
    fireEvent.press(getByLabelText(/^Fondos del mes\./));
    fireEvent.press(getByLabelText(/^Guardar/));
    await waitFor(() => expect(movementService.save).toHaveBeenCalledWith(expect.objectContaining({ fundedFromCategoryId: 0, cardId: 0 })));
  });

  it('al editar con el ahorro, el saldo no descuenta dos veces lo que ya había salido', async () => {
    const { findByText } = render(
      <Envoltura><AnotarScreen navigation={nav()} route={{ params: { movement: gasto({ fundedFromCategoryId: 2, confirmed: true }) } } as any} /></Envoltura>);
    /* Hay 900.000 contando ya los 45.000 de este gasto: sin cambiar el monto, queda igual. */
    expect(await findByText(/Ahorro viaje queda en .*900\.000/)).toBeTruthy();
  });

  it('las cuotas de una compra no se cambian al editar: lo dice y no las manda', async () => {
    const { findByText, queryByLabelText, getByLabelText } = render(
      <Envoltura><AnotarScreen navigation={nav()} route={{ params: { movement: gasto({
        cardId: 7, installmentNumber: 2, installmentTotal: 6, confirmed: true }) } } as any} /></Envoltura>);
    expect(await findByText(/^Cuota 2 de 6\. Para cambiar las cuotas, borra la compra/)).toBeTruthy();
    expect(queryByLabelText('6 cuotas')).toBeNull();
    fireEvent.press(getByLabelText(/^Guardar/));
    await waitFor(() => expect(movementService.save).toHaveBeenCalled());
    expect((movementService.save as jest.Mock).mock.calls[0][0]).toEqual(expect.objectContaining({ cardId: 7 }));
    expect((movementService.save as jest.Mock).mock.calls[0][0]).not.toHaveProperty('installments');
  });

  it('eliminar pide confirmación y borra ese movimiento', async () => {
    const navegacion = nav();
    const { findByLabelText } = render(
      <Envoltura><AnotarScreen navigation={navegacion} route={{ params: { movement: gasto() } } as any} /></Envoltura>);
    fireEvent.press(await findByLabelText('Eliminar el movimiento mercado de la semana'));
    expect(Alert.alert).toHaveBeenCalled();
    expect(movementService.delete).not.toHaveBeenCalled();
    confirmarUltimaAlerta();
    await waitFor(() => expect(movementService.delete).toHaveBeenCalledWith('m9'));
    expect(navegacion.goBack).toHaveBeenCalled();
  });

  it('cerrar con cambios pregunta, con el mensaje de cambios sin guardar', async () => {
    const navegacion = nav();
    const { findByLabelText, getByLabelText, getByText } = render(
      <Envoltura><AnotarScreen navigation={navegacion} route={{ params: { movement: gasto() } } as any} /></Envoltura>);
    await findByLabelText('Categoría Casa. Cambiar la categoría');
    fireEvent.press(getByLabelText('Ya pagado'));
    fireEvent.press(getByLabelText('Cerrar sin guardar'));
    expect(getByText('Los cambios no se han guardado. Si sales ahora, se pierden.')).toBeTruthy();
    expect(navegacion.goBack).not.toHaveBeenCalled();
  });
});

describe('El sub-gasto también es la pantalla de Anotar', () => {
  const padre = { id: 'p1', userId: '3', categoryId: '27', categoryName: 'Casa', categoryType: 'EXPENSE', amount: 300000,
    description: 'Mercado del mes', date: '2026-11-01', confirmed: false };

  it('va en la categoría del padre, colgado de él, pagado y sin "Pagado con"', async () => {
    const navegacion = nav();
    const { findByLabelText, getByLabelText, queryByLabelText } = render(
      <Envoltura><AnotarScreen navigation={navegacion} route={{ params: { parentMovement: padre } } as any} /></Envoltura>);
    expect(await findByLabelText(/^Sub-gasto de Mercado del mes\. Presupuesto/)).toBeTruthy();
    expect(queryByLabelText(/^Pagado con/)).toBeNull();
    expect(queryByLabelText('Por pagar')).toBeNull();
    teclear(getByLabelText, ['2', '0', 'tres ceros']);
    await waitFor(() => expect(getByLabelText(/^Registrar sub-gasto/).props.accessibilityState?.disabled).not.toBe(true));
    fireEvent.press(getByLabelText(/^Registrar sub-gasto/));
    await waitFor(() => expect(movementService.save).toHaveBeenCalledTimes(1));
    const datos = (movementService.save as jest.Mock).mock.calls[0][0];
    expect(datos).toEqual(expect.objectContaining({ parentMovementId: 'p1', categoryId: '27', amount: 20000, confirmed: true }));
    expect(datos).not.toHaveProperty('id');
    expect(datos).not.toHaveProperty('fundedFromCategoryId');
    expect(showToast).toHaveBeenCalledWith('success', 'Sub-gasto registrado', expect.any(String));
  });
});
