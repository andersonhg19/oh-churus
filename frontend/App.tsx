import React from 'react';
import { StatusBar } from 'expo-status-bar';
import { ThemeProvider, useTheme } from './src/contexts/ThemeContext';
import { AuthProvider } from './src/contexts/AuthContext';
import { ToastProvider } from './src/contexts/ToastContext';
import { ToastContainer } from './src/components/organisms/ToastContainer';
import AppNavigator from './src/navigation/AppNavigator';
import ErrorBoundary from './src/components/organisms/ErrorBoundary';

/* La barra de estado sigue al tema: con el tema claro, el texto claro fijo no
   se leia sobre el fondo claro. */
function BarraDeEstado() {
  const { isDark } = useTheme();
  return <StatusBar style={isDark ? 'light' : 'dark'} />;
}

export default function App() {
  return (
    <ThemeProvider>
      {/* Ultima red: cada pantalla ya tiene su propio limite (ver AppNavigator);
          este atrapa lo que falle fuera de ellas, para que nunca quede en blanco. */}
      <ErrorBoundary nombre="App">
        <AuthProvider>
          <ToastProvider>
            <BarraDeEstado />
            <AppNavigator />
            <ToastContainer />
          </ToastProvider>
        </AuthProvider>
      </ErrorBoundary>
    </ThemeProvider>
  );
}
