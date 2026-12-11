import React, { createContext, useContext, useState, useEffect, useCallback, ReactNode } from 'react';
import AsyncStorage from '@react-native-async-storage/async-storage';
import { darkColors, lightColors, ThemeColors } from '../theme/colors';
import { useTemaDelSistema } from '../hooks/useTemaDelSistema';

const THEME_KEY = '@oh_churus_theme';

interface ThemeContextType {
  colors: ThemeColors;
  isDark: boolean;
  toggleTheme: () => void;
}

const ThemeContext = createContext<ThemeContextType>({
  colors: darkColors,
  isDark: true,
  toggleTheme: () => {},
});

export const useTheme = () => useContext(ThemeContext);

interface ThemeProviderProps {
  children: ReactNode;
}

export const ThemeProvider: React.FC<ThemeProviderProps> = ({ children }) => {
  /*
   * Lo que la persona eligio con el interruptor de Ajustes (null = nunca lo
   * toco). Sin eleccion, el tema sigue al del telefono o del navegador; si
   * el sistema no dice nada, oscuro, que es como la app arranco siempre.
   * En cuanto se elige, manda la eleccion (decision 27 de la guia 06).
   */
  const [elegido, setElegido] = useState<boolean | null>(null);
  const sistema = useTemaDelSistema();
  const isDark = elegido ?? (sistema ? sistema === 'dark' : true);

  useEffect(() => {
    const loadTheme = async () => {
      try {
        const saved = await AsyncStorage.getItem(THEME_KEY);
        if (saved !== null) {
          setElegido(saved === 'dark');
        }
      } catch {
        // Sin eleccion guardada: se sigue al sistema
      }
    };
    loadTheme();
  }, []);

  const toggleTheme = useCallback(async () => {
    const newIsDark = !isDark;
    setElegido(newIsDark);
    try {
      await AsyncStorage.setItem(THEME_KEY, newIsDark ? 'dark' : 'light');
    } catch {
      // Silently fail
    }
  }, [isDark]);

  const colors = isDark ? darkColors : lightColors;

  return (
    <ThemeContext.Provider value={{ colors, isDark, toggleTheme }}>
      {children}
    </ThemeContext.Provider>
  );
};
