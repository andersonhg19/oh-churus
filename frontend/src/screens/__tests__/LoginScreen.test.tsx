import React from 'react';
import { render, fireEvent, waitFor } from '@testing-library/react-native';
import LoginScreen from '../auth/LoginScreen';
import { ThemeProvider } from '../../contexts/ThemeContext';
import { AuthProvider } from '../../contexts/AuthContext';
import { Alert } from 'react-native';

jest.mock('../../services/authService', () => ({
  authService: {
    login: jest.fn().mockResolvedValue({ correct: true, object: { token: 't', userId: '1', name: 'N', email: 'e' } }),
    register: jest.fn(),
  },
}));

jest.spyOn(Alert, 'alert');

const mockNavigation = { navigate: jest.fn(), goBack: jest.fn() } as any;
const mockRoute = { params: {} } as any;

const Wrapper: React.FC<{ children: React.ReactNode }> = ({ children }) => (
  <ThemeProvider><AuthProvider>{children}</AuthProvider></ThemeProvider>
);

describe('LoginScreen', () => {
  beforeEach(() => jest.clearAllMocks());

  it('renders login form elements', () => {
    const { getByText, getByPlaceholderText } = render(
      <LoginScreen navigation={mockNavigation} route={mockRoute} />,
      { wrapper: Wrapper },
    );
    expect(getByText('Oh Churus!')).toBeTruthy();
    expect(getByText('Iniciar sesión')).toBeTruthy();
    expect(getByPlaceholderText('tu@correo.com')).toBeTruthy();
    expect(getByPlaceholderText('Tu contraseña')).toBeTruthy();
  });

  it('renders squirrel mascot', () => {
    const { getByText } = render(
      <LoginScreen navigation={mockNavigation} route={mockRoute} />,
      { wrapper: Wrapper },
    );
    expect(getByText('🐿️')).toBeTruthy();
  });

  it('shows validation errors when fields are empty', async () => {
    const { getByText } = render(
      <LoginScreen navigation={mockNavigation} route={mockRoute} />,
      { wrapper: Wrapper },
    );
    fireEvent.press(getByText('Iniciar sesión'));
    await waitFor(() => {
      expect(getByText('El correo electrónico es obligatorio')).toBeTruthy();
      expect(getByText('La contraseña es obligatoria')).toBeTruthy();
    });
  });

  it('navigates to register screen', () => {
    const { getByText } = render(
      <LoginScreen navigation={mockNavigation} route={mockRoute} />,
      { wrapper: Wrapper },
    );
    fireEvent.press(getByText('Regístrate'));
    expect(mockNavigation.navigate).toHaveBeenCalledWith('Register');
  });

  it('renders tagline', () => {
    const { getByText } = render(
      <LoginScreen navigation={mockNavigation} route={mockRoute} />,
      { wrapper: Wrapper },
    );
    expect(getByText('Tu asistente para la vida cotidiana')).toBeTruthy();
  });

  /* El "Ir" del teclado no enviaba el formulario, y sin pistas de
     autocompletado el celular no ofrecia la clave guardada. */
  it('"Ir" en el teclado de la contraseña entra, y los campos dan pistas al gestor de claves', async () => {
    const { authService } = require('../../services/authService');
    const { getByLabelText } = render(
      <LoginScreen navigation={mockNavigation} route={mockRoute} />,
      { wrapper: Wrapper },
    );
    const correo = getByLabelText('Correo electrónico');
    const clave = getByLabelText('Contraseña');
    expect(correo.props.autoComplete).toBe('email');
    expect(correo.props.autoCapitalize).toBe('none');
    expect(clave.props.autoComplete).toBe('current-password');
    fireEvent.changeText(correo, 'ana@ejemplo.invalid');
    fireEvent.changeText(clave, 'Clave1234');
    fireEvent(clave, 'submitEditing');
    await waitFor(() => expect(authService.login).toHaveBeenCalled());
  });
});
