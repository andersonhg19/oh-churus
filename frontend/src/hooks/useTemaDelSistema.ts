import { useColorScheme } from 'react-native';

/**
 * El tema del telefono o del navegador: 'dark', 'light' o null si no lo dice.
 * Aparte en su propio modulo para que las pruebas puedan fijarlo.
 */
export const useTemaDelSistema = (): 'dark' | 'light' | null => {
  const tema = useColorScheme();
  return tema === 'dark' || tema === 'light' ? tema : null;
};
