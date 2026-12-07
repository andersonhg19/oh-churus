/*
 * TIENDAS: la cuenta y la privacidad.
 *
 * Google Play y App Store exigen borrar la cuenta desde la app; la Ley 1581
 * pide poder consultar, rectificar y suprimir. Estas pruebas fijan las reglas
 * de las pantallas: lo que no esta encendido en la instalacion no se ofrece,
 * borrar pide la contrasena y la palabra BORRAR, y recuperar la clave no
 * delata si un correo tiene cuenta.
 */
import React from 'react';
import { render, fireEvent, waitFor } from '@testing-library/react-native';
import { ThemeProvider } from '../../contexts/ThemeContext';
import * as AuthContext from '../../contexts/AuthContext';
import MiCuentaScreen from '../cuenta/MiCuentaScreen';
import OlvideClaveScreen from '../cuenta/OlvideClaveScreen';
import RestablecerScreen from '../cuenta/RestablecerScreen';
import VerificarCorreoScreen from '../cuenta/VerificarCorreoScreen';
import LegalScreen from '../cuenta/LegalScreen';
import { authService } from '../../services/authService';

jest.mock('@react-navigation/native', () => ({
  useFocusEffect: (cb: any) => { const { useEffect } = require('react'); useEffect(() => { const c = cb(); return typeof c === 'function' ? c : undefined; }, []); },
  useNavigation: () => ({ navigate: jest.fn(), goBack: jest.fn() }),
}));

jest.mock('../../services/authService', () => ({
  authService: {
    capacidades: jest.fn(),
    getUser: jest.fn(),
    updateUser: jest.fn(),
    enviarVerificacion: jest.fn(),
    borrarMiCuenta: jest.fn(),
    olvideMiClave: jest.fn(),
    restablecerClave: jest.fn(),
    verificarCorreo: jest.fn(),
  },
}));

const logout = jest.fn();
const updateUser = jest.fn();
jest.spyOn(AuthContext, 'useAuth').mockReturnValue({
  user: { userId: '1', name: 'Ana', email: 'ana@correo.com', budgetStartDay: 1 },
  token: 'tok', loading: false, isAuthenticated: true, esAdmin: false,
  login: jest.fn(), register: jest.fn(), logout, updateUser,
} as any);

const Wrapper: React.FC<{ children: React.ReactNode }> = ({ children }) => <ThemeProvider>{children}</ThemeProvider>;
const nav = () => ({ navigate: jest.fn(), goBack: jest.fn(), canGoBack: jest.fn(() => true) }) as any;
const capacidades = (c: Partial<Record<string, any>>) =>
  (authService.capacidades as jest.Mock).mockResolvedValue({ correct: true, object: { registroAbierto: false, correoDisponible: false, borrarCuentaHabilitado: false, versionPrivacidad: '1.0', ...c } });
const toast = () => (globalThis as any).__mockShowToast as jest.Mock;

beforeEach(() => {
  jest.clearAllMocks();
  capacidades({});
  (authService.getUser as jest.Mock).mockResolvedValue({ correct: true, object: { id: 1, name: 'Ana', email: 'ana@correo.com', emailVerified: false } });
});

describe('Mi cuenta: borrar la cuenta', () => {
  it('si la instalación no lo tiene encendido, no se ofrece', async () => {
    const q = render(<MiCuentaScreen navigation={nav()} />, { wrapper: Wrapper });
    await waitFor(() => expect(authService.capacidades).toHaveBeenCalled());
    expect(q.queryByText('Borrar mi cuenta')).toBeNull();
  });

  it('pide la contraseña y la palabra BORRAR; sin las dos el botón no hace nada', async () => {
    capacidades({ borrarCuentaHabilitado: true });
    const q = render(<MiCuentaScreen navigation={nav()} />, { wrapper: Wrapper });
    fireEvent.press(await q.findByText('Quiero borrar mi cuenta'));
    fireEvent.changeText(q.getByPlaceholderText('BORRAR'), 'BORRAR');
    fireEvent.press(q.getByText('Sí, borrar mi cuenta'));
    expect(authService.borrarMiCuenta).not.toHaveBeenCalled();
  });

  it('con las dos, borra y cierra la sesión; y avisa que lo del hogar queda para la otra persona', async () => {
    capacidades({ borrarCuentaHabilitado: true });
    (authService.borrarMiCuenta as jest.Mock).mockResolvedValue({ correct: true });
    const q = render(<MiCuentaScreen navigation={nav()} />, { wrapper: Wrapper });
    fireEvent.press(await q.findByText('Quiero borrar mi cuenta'));
    expect(q.getByText(/queda para la otra persona/)).toBeTruthy();
    fireEvent.changeText(q.getByLabelText('Tu contraseña'), 'ClaveDeAna1');
    fireEvent.changeText(q.getByPlaceholderText('BORRAR'), 'borrar');
    fireEvent.press(q.getByText('Sí, borrar mi cuenta'));
    await waitFor(() => expect(authService.borrarMiCuenta).toHaveBeenCalledWith('ClaveDeAna1', 'borrar'));
    await waitFor(() => expect(logout).toHaveBeenCalled());
  });

  it('si el servidor no borra, la sesión sigue y se dice por qué', async () => {
    capacidades({ borrarCuentaHabilitado: true });
    (authService.borrarMiCuenta as jest.Mock).mockResolvedValue({ correct: false, message: 'Contraseña incorrecta' });
    const q = render(<MiCuentaScreen navigation={nav()} />, { wrapper: Wrapper });
    fireEvent.press(await q.findByText('Quiero borrar mi cuenta'));
    fireEvent.changeText(q.getByLabelText('Tu contraseña'), 'otra');
    fireEvent.changeText(q.getByPlaceholderText('BORRAR'), 'BORRAR');
    fireEvent.press(q.getByText('Sí, borrar mi cuenta'));
    await waitFor(() => expect(toast()).toHaveBeenCalledWith('error', 'No se borró', 'Contraseña incorrecta'));
    expect(logout).not.toHaveBeenCalled();
  });
});

describe('Mi cuenta: consultar y rectificar', () => {
  it('corrige el nombre y el correo', async () => {
    (authService.updateUser as jest.Mock).mockResolvedValue({ correct: true });
    const q = render(<MiCuentaScreen navigation={nav()} />, { wrapper: Wrapper });
    fireEvent.changeText(q.getByLabelText('Nombre'), 'Ana María');
    fireEvent.press(q.getByText('Guardar mis datos'));
    await waitFor(() => expect(authService.updateUser).toHaveBeenCalledWith(expect.objectContaining({ id: '1', name: 'Ana María', email: 'ana@correo.com' })));
    expect(updateUser).toHaveBeenCalledWith({ name: 'Ana María', email: 'ana@correo.com' });
  });

  it('descargar los datos lleva a Exportar, y la política se lee desde aquí', () => {
    const n = nav();
    const q = render(<MiCuentaScreen navigation={n} />, { wrapper: Wrapper });
    fireEvent.press(q.getByText('Descargar mis datos (Excel)'));
    expect(n.navigate).toHaveBeenCalledWith('ExportImport');
    fireEvent.press(q.getByText('Política de privacidad'));
    expect(n.navigate).toHaveBeenCalledWith('Legal', { doc: 'privacidad' });
  });

  it('correo sin confirmar: ofrece reenviar el enlace solo si hay correo saliente', async () => {
    const sin = render(<MiCuentaScreen navigation={nav()} />, { wrapper: Wrapper });
    expect(await sin.findByText(/no está confirmado/)).toBeTruthy();
    expect(sin.queryByText('Enviarme el enlace')).toBeNull();
    sin.unmount();

    capacidades({ correoDisponible: true });
    (authService.enviarVerificacion as jest.Mock).mockResolvedValue({ correct: true });
    const con = render(<MiCuentaScreen navigation={nav()} />, { wrapper: Wrapper });
    fireEvent.press(await con.findByText('Enviarme el enlace'));
    await waitFor(() => expect(authService.enviarVerificacion).toHaveBeenCalled());
  });
});

describe('Recuperar la contraseña', () => {
  it('después de pedir el enlace dice lo mismo exista o no la cuenta', async () => {
    (authService.olvideMiClave as jest.Mock).mockResolvedValue({ correct: true });
    const q = render(<OlvideClaveScreen navigation={nav()} />, { wrapper: Wrapper });
    fireEvent.changeText(q.getByPlaceholderText('tu@correo.com'), 'quien@correo.com');
    fireEvent.press(q.getByText('Enviar enlace'));
    expect(await q.findByText(/Si hay una cuenta con ese correo/)).toBeTruthy();
    expect(authService.olvideMiClave).toHaveBeenCalledWith('quien@correo.com');
  });

  it('el enlace trae el código y la contraseña nueva debe ser segura', async () => {
    (authService.restablecerClave as jest.Mock).mockResolvedValue({ correct: true });
    const n = nav();
    const q = render(<RestablecerScreen navigation={n} route={{ params: { token: 'abc123' } }} />, { wrapper: Wrapper });
    fireEvent.changeText(q.getByPlaceholderText('Mínimo 8, con letras y números'), 'corta');
    fireEvent.press(q.getByText('Guardar contraseña'));
    expect(authService.restablecerClave).not.toHaveBeenCalled();
    fireEvent.changeText(q.getByPlaceholderText('Mínimo 8, con letras y números'), 'ClaveNueva9');
    fireEvent.press(q.getByText('Guardar contraseña'));
    await waitFor(() => expect(authService.restablecerClave).toHaveBeenCalledWith('abc123', 'ClaveNueva9'));
    expect(n.navigate).toHaveBeenCalledWith('Login');
  });
});

describe('Confirmar el correo', () => {
  it('con el enlace se confirma solo al abrir', async () => {
    (authService.verificarCorreo as jest.Mock).mockResolvedValue({ correct: true });
    const q = render(<VerificarCorreoScreen navigation={nav()} route={{ params: { token: 'tok-1' } }} />, { wrapper: Wrapper });
    expect(await q.findByText('Tu correo quedó confirmado.')).toBeTruthy();
    expect(authService.verificarCorreo).toHaveBeenCalledTimes(1);
  });

  it('un enlace vencido deja pegar otro código', async () => {
    (authService.verificarCorreo as jest.Mock).mockResolvedValue({ correct: false, message: 'El enlace no es válido o ya venció' });
    const q = render(<VerificarCorreoScreen navigation={nav()} route={{ params: { token: 'viejo' } }} />, { wrapper: Wrapper });
    expect(await q.findByText('El enlace no es válido o ya venció')).toBeTruthy();
    expect(q.getByPlaceholderText('Pega aquí el código')).toBeTruthy();
  });
});

describe('Legal', () => {
  it('muestra la política o los términos según la ruta', () => {
    const p = render(<LegalScreen navigation={nav()} route={{ params: { doc: 'privacidad' } }} />, { wrapper: Wrapper });
    expect(p.getByText(/Política de tratamiento de datos personales/)).toBeTruthy();
    p.unmount();
    const t = render(<LegalScreen navigation={nav()} route={{ params: { doc: 'terminos' } }} />, { wrapper: Wrapper });
    expect(t.queryByText(/Política de tratamiento de datos personales/)).toBeNull();
  });
});
