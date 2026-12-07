import React from 'react';
import { render, fireEvent, waitFor } from '@testing-library/react-native';
import RegisterScreen from '../auth/RegisterScreen';
import { ThemeProvider } from '../../contexts/ThemeContext';
import { AuthProvider } from '../../contexts/AuthContext';

jest.mock('../../services/authService', () => ({
  authService: {
    login: jest.fn(),
    register: jest.fn().mockResolvedValue({ correct: true, object: { token: 't', userId: '1', name: 'N', email: 'e' } }),
  },
}));

const mockNavigation = { navigate: jest.fn(), goBack: jest.fn() } as any;
const mockRoute = { params: {} } as any;

const Wrapper: React.FC<{ children: React.ReactNode }> = ({ children }) => (
  <ThemeProvider><AuthProvider>{children}</AuthProvider></ThemeProvider>
);

describe('RegisterScreen', () => {
  beforeEach(() => jest.clearAllMocks());

  it('renders register form elements', () => {
    const { getByText, getByPlaceholderText } = render(
      <RegisterScreen navigation={mockNavigation} route={mockRoute} />,
      { wrapper: Wrapper },
    );
    expect(getByText('Oh Churus!')).toBeTruthy();
    expect(getByText('Crear cuenta')).toBeTruthy();
    expect(getByPlaceholderText('Tu nombre')).toBeTruthy();
    expect(getByPlaceholderText('tu@correo.com')).toBeTruthy();
    expect(getByPlaceholderText('Mínimo 8, con letras y números')).toBeTruthy();
  });

  it('shows validation errors when fields are empty', async () => {
    const { getByText, queryByText } = render(
      <RegisterScreen navigation={mockNavigation} route={mockRoute} />,
      { wrapper: Wrapper },
    );
    fireEvent.press(getByText('Crear cuenta'));
    await waitFor(() => {
      // Al menos uno de los mensajes de validacion debe aparecer
      const hasNameError = queryByText(/Nombre.*obligatorio/);
      const hasEmailError = queryByText(/correo.*obligatorio/i);
      const hasPassError = queryByText(/contraseña.*obligatoria/i);
      expect(hasNameError || hasEmailError || hasPassError).toBeTruthy();
    });
  });

  it('shows password length error for short passwords', async () => {
    const { getByText, getByPlaceholderText } = render(
      <RegisterScreen navigation={mockNavigation} route={mockRoute} />,
      { wrapper: Wrapper },
    );
    fireEvent.changeText(getByPlaceholderText('Tu nombre'), 'Test');
    fireEvent.changeText(getByPlaceholderText('tu@correo.com'), 'a@b.com');
    fireEvent.changeText(getByPlaceholderText('Mínimo 8, con letras y números'), '123');
    fireEvent.press(getByText('Crear cuenta'));
    await waitFor(() => {
      expect(getByText('Mínimo 8 caracteres, con al menos una letra y un número')).toBeTruthy();
    });
  });

  it('navigates back to login', () => {
    const { getByText } = render(
      <RegisterScreen navigation={mockNavigation} route={mockRoute} />,
      { wrapper: Wrapper },
    );
    fireEvent.press(getByText('Inicia sesión'));
    expect(mockNavigation.goBack).toHaveBeenCalled();
  });

  it('shows tagline', () => {
    const { getByText } = render(
      <RegisterScreen navigation={mockNavigation} route={mockRoute} />,
      { wrapper: Wrapper },
    );
    expect(getByText('Crea tu cuenta y empieza a organizar tu vida')).toBeTruthy();
  });

  /* Ley 1581: la autorizacion es expresa y previa. Sin la casilla no se crea
     la cuenta, y lo que se manda al servidor lleva la autorizacion. */
  describe('autorización de datos', () => {
    const { authService } = require('../../services/authService');
    const llenar = (q: any) => {
      fireEvent.changeText(q.getByPlaceholderText('Tu nombre'), 'Ana');
      fireEvent.changeText(q.getByPlaceholderText('tu@correo.com'), 'ana@correo.com');
      fireEvent.changeText(q.getByPlaceholderText('Mínimo 8, con letras y números'), 'ClaveSegura1');
    };

    it('sin marcar la casilla no se crea la cuenta', async () => {
      const q = render(<RegisterScreen navigation={mockNavigation} route={mockRoute} />, { wrapper: Wrapper });
      llenar(q);
      fireEvent.press(q.getByText('Crear cuenta'));
      await waitFor(() => expect(q.getByText('Para crear la cuenta debes aceptar la política de privacidad')).toBeTruthy());
      expect(authService.register).not.toHaveBeenCalled();
    });

    it('marcada, el registro lleva la autorización', async () => {
      const q = render(<RegisterScreen navigation={mockNavigation} route={mockRoute} />, { wrapper: Wrapper });
      llenar(q);
      const casilla = q.getByRole('checkbox');
      expect(casilla.props.accessibilityState).toEqual({ checked: false });
      fireEvent.press(casilla);
      fireEvent.press(q.getByText('Crear cuenta'));
      await waitFor(() => expect(authService.register).toHaveBeenCalledWith(
        expect.objectContaining({ email: 'ana@correo.com', aceptaPrivacidad: true })));
    });

    it('la política y los términos se pueden leer antes de aceptar', () => {
      const q = render(<RegisterScreen navigation={mockNavigation} route={mockRoute} />, { wrapper: Wrapper });
      fireEvent.press(q.getByText('Política de privacidad'));
      expect(mockNavigation.navigate).toHaveBeenCalledWith('Legal', { doc: 'privacidad' });
      fireEvent.press(q.getByText('Términos'));
      expect(mockNavigation.navigate).toHaveBeenCalledWith('Legal', { doc: 'terminos' });
    });
  });
});
