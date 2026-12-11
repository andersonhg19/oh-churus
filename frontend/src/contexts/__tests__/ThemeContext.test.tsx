import React from 'react';
import { render, fireEvent, screen, act } from '@testing-library/react-native';
import { Text, TouchableOpacity } from 'react-native';
import { ThemeProvider, useTheme } from '../ThemeContext';
import AsyncStorage from '@react-native-async-storage/async-storage';
import { darkColors, lightColors } from '../../theme/colors';
import { useTemaDelSistema } from '../../hooks/useTemaDelSistema';

jest.mock('../../hooks/useTemaDelSistema', () => ({ useTemaDelSistema: jest.fn(() => null) }));
const temaDelSistema = useTemaDelSistema as jest.Mock;

const ThemeConsumer = () => {
  const { colors, isDark, toggleTheme } = useTheme();
  return (
    <>
      <Text testID="isDark">{String(isDark)}</Text>
      <Text testID="bgColor">{colors.background}</Text>
      <TouchableOpacity testID="toggleBtn" onPress={toggleTheme}>
        <Text>Toggle</Text>
      </TouchableOpacity>
    </>
  );
};

describe('ThemeContext', () => {
  beforeEach(() => {
    temaDelSistema.mockReturnValue(null);
    (AsyncStorage.getItem as jest.Mock).mockResolvedValue(null);
  });

  it('provides dark theme by default', () => {
    render(
      <ThemeProvider>
        <ThemeConsumer />
      </ThemeProvider>,
    );
    expect(screen.getByTestId('isDark').props.children).toBe('true');
    expect(screen.getByTestId('bgColor').props.children).toBe(darkColors.background);
  });

  it('toggleTheme switches to light colors', async () => {
    render(
      <ThemeProvider>
        <ThemeConsumer />
      </ThemeProvider>,
    );

    await act(async () => {
      fireEvent.press(screen.getByTestId('toggleBtn'));
    });

    expect(screen.getByTestId('isDark').props.children).toBe('false');
    expect(screen.getByTestId('bgColor').props.children).toBe(lightColors.background);
  });

  it('toggleTheme switches back to dark colors on second toggle', async () => {
    render(
      <ThemeProvider>
        <ThemeConsumer />
      </ThemeProvider>,
    );

    await act(async () => {
      fireEvent.press(screen.getByTestId('toggleBtn'));
    });
    await act(async () => {
      fireEvent.press(screen.getByTestId('toggleBtn'));
    });

    expect(screen.getByTestId('isDark').props.children).toBe('true');
    expect(screen.getByTestId('bgColor').props.children).toBe(darkColors.background);
  });

  describe('sigue al sistema mientras la persona no elige (decision 27)', () => {
    const montar = () => render(<ThemeProvider><ThemeConsumer /></ThemeProvider>);

    it('telefono en claro y sin eleccion guardada: claro', async () => {
      temaDelSistema.mockReturnValue('light');
      montar();
      await act(async () => {});
      expect(screen.getByTestId('isDark').props.children).toBe('false');
      expect(screen.getByTestId('bgColor').props.children).toBe(lightColors.background);
    });

    it('telefono en oscuro y sin eleccion guardada: oscuro', async () => {
      temaDelSistema.mockReturnValue('dark');
      montar();
      await act(async () => {});
      expect(screen.getByTestId('isDark').props.children).toBe('true');
    });

    it('si la persona ya eligio, manda su eleccion aunque el sistema diga otra cosa', async () => {
      temaDelSistema.mockReturnValue('light');
      (AsyncStorage.getItem as jest.Mock).mockResolvedValue('dark');
      montar();
      await act(async () => {});
      expect(screen.getByTestId('isDark').props.children).toBe('true');
    });

    it('al tocar el interruptor se guarda lo contrario de lo que se ve', async () => {
      temaDelSistema.mockReturnValue('light');
      montar();
      await act(async () => {});
      await act(async () => {
        fireEvent.press(screen.getByTestId('toggleBtn'));
      });
      expect(screen.getByTestId('isDark').props.children).toBe('true');
      expect(AsyncStorage.setItem).toHaveBeenCalledWith('@oh_churus_theme', 'dark');
    });
  });
});
