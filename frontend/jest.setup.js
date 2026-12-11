// Ninguna suite puede llamar a un servidor real: sin esto, la URL por defecto
// (localhost:8820) es el gateway de PRODUCCION cuando las pruebas corren en el
// servidor de casa. Un puerto muerto no sale a la red.
process.env.EXPO_PUBLIC_API_URL = 'http://127.0.0.1:1';

jest.mock('@react-native-async-storage/async-storage', () => ({
  setItem: jest.fn(() => Promise.resolve()),
  getItem: jest.fn(() => Promise.resolve(null)),
  removeItem: jest.fn(() => Promise.resolve()),
  multiRemove: jest.fn(() => Promise.resolve()),
}));

// En las pruebas no hay Keychain/Keystore: el almacen seguro dice "no
// disponible" y el token va a AsyncStorage (el mock de arriba), como en la web.
// La eleccion entre uno y otro se prueba en almacenDeSesion.test.ts.
jest.mock('expo-secure-store', () => ({
  isAvailableAsync: jest.fn(() => Promise.resolve(false)),
  getItemAsync: jest.fn(() => Promise.resolve(null)),
  setItemAsync: jest.fn(() => Promise.resolve()),
  deleteItemAsync: jest.fn(() => Promise.resolve()),
}));

// El tema del sistema: en las pruebas "no dice nada", asi que la app arranca
// oscura como siempre y las pruebas de contraste miran el tema de siempre.
// Seguir al sistema se prueba en ThemeContext.test.tsx.
jest.mock('./src/hooks/useTemaDelSistema', () => ({ useTemaDelSistema: () => null }));

// useToast is consumed by most screens. Stub it globally so component/screen
// tests don't need to wrap everything in a ToastProvider. ToastProvider itself
// is kept real (requireActual); the provider's own logic is exercised by its
// dedicated unit test, which unmocks this module.
globalThis.__mockShowToast = jest.fn();
globalThis.__mockHideToast = jest.fn();
jest.mock('./src/contexts/ToastContext', () => {
  const actual = jest.requireActual('./src/contexts/ToastContext');
  return {
    __esModule: true,
    ...actual,
    useToast: () => ({
      toasts: [],
      showToast: globalThis.__mockShowToast,
      hideToast: globalThis.__mockHideToast,
    }),
  };
});

// Silencia warnings INOFENSIVOS de consola en tests (animaciones que actualizan
// estado tras el render -> "not wrapped in act"). No afectan los asserts; jest
// sigue reportando fallos reales por su cuenta. Cualquier otro error se imprime.
const __IGNORED_LOGS = [
  'not wrapped in act',
  'Animated:',
  'useNativeDriver',
];
const __origError = console.error;
const __origWarn = console.warn;
const __shouldIgnore = (args) =>
  typeof args[0] === 'string' && __IGNORED_LOGS.some((p) => args[0].includes(p));
console.error = (...args) => { if (!__shouldIgnore(args)) __origError(...args); };
console.warn = (...args) => { if (!__shouldIgnore(args)) __origWarn(...args); };
