import { Platform } from 'react-native';
import AsyncStorage from '@react-native-async-storage/async-storage';
import * as SecureStore from 'expo-secure-store';
import {
  CLAVE_TOKEN,
  CLAVE_TOKEN_SEGURA,
  leerToken,
  guardarToken,
  borrarToken,
  __reiniciarParaPruebas,
} from '../almacenDeSesion';

/**
 * plan-a-tope T3: en el telefono el token iba en AsyncStorage, sin cifrar.
 * Ahora va al almacen seguro del sistema (Keychain / Keystore); en la web se
 * queda donde estaba para que nadie pierda la sesion al desplegar.
 */
describe('Donde se guarda el token de la sesion', () => {
  const plataformaOriginal = Platform.OS;
  const ponerPlataforma = (os: string) =>
    Object.defineProperty(Platform, 'OS', { value: os, configurable: true, writable: true });

  const seguroDisponible = (si: boolean) =>
    (SecureStore.isAvailableAsync as jest.Mock).mockResolvedValue(si);

  beforeEach(() => {
    jest.clearAllMocks();
    __reiniciarParaPruebas();
    (AsyncStorage.getItem as jest.Mock).mockResolvedValue(null);
    (SecureStore.getItemAsync as jest.Mock).mockResolvedValue(null);
  });

  afterAll(() => {
    ponerPlataforma(plataformaOriginal);
    (SecureStore.isAvailableAsync as jest.Mock).mockResolvedValue(false);
  });

  describe('en el telefono', () => {
    beforeEach(() => {
      ponerPlataforma('android');
      seguroDisponible(true);
    });

    it('guarda el token en el almacen cifrado y no en AsyncStorage', async () => {
      await guardarToken('tok-1');

      expect(SecureStore.setItemAsync).toHaveBeenCalledWith(CLAVE_TOKEN_SEGURA, 'tok-1');
      expect(AsyncStorage.setItem).not.toHaveBeenCalled();
    });

    it('la clave del almacen seguro no lleva "@" (SecureStore no la admite)', () => {
      expect(CLAVE_TOKEN_SEGURA).toMatch(/^[A-Za-z0-9._-]+$/);
    });

    it('lo lee del almacen cifrado', async () => {
      (SecureStore.getItemAsync as jest.Mock).mockResolvedValue('tok-2');

      await expect(leerToken()).resolves.toBe('tok-2');
      expect(AsyncStorage.getItem).not.toHaveBeenCalledWith(CLAVE_TOKEN);
    });

    it('un token viejo de AsyncStorage se muda al almacen cifrado sin cerrar la sesion', async () => {
      (AsyncStorage.getItem as jest.Mock).mockImplementation((k: string) =>
        Promise.resolve(k === CLAVE_TOKEN ? 'tok-viejo' : null));

      await expect(leerToken()).resolves.toBe('tok-viejo');
      expect(SecureStore.setItemAsync).toHaveBeenCalledWith(CLAVE_TOKEN_SEGURA, 'tok-viejo');
      expect(AsyncStorage.removeItem).toHaveBeenCalledWith(CLAVE_TOKEN);
    });

    it('varias lecturas a la vez durante la mudanza reciben todas el token (ninguna sale sin sesion)', async () => {
      /* Almacenes en memoria, lentos a proposito, para que las lecturas se crucen. */
      const lento = <T,>(v: T) => new Promise<T>((r) => setTimeout(() => r(v), 5));
      let enAsync: string | null = 'tok-viejo';
      let enSeguro: string | null = null;
      (AsyncStorage.getItem as jest.Mock).mockImplementation(() => lento(enAsync));
      (AsyncStorage.removeItem as jest.Mock).mockImplementation(async () => { await lento(0); enAsync = null; });
      (SecureStore.getItemAsync as jest.Mock).mockImplementation(() => lento(enSeguro));
      (SecureStore.setItemAsync as jest.Mock).mockImplementation(async (_k: string, v: string) => { await lento(0); enSeguro = v; });

      const lecturas = await Promise.all([leerToken(), leerToken(), leerToken(), leerToken()]);

      expect(lecturas).toEqual(['tok-viejo', 'tok-viejo', 'tok-viejo', 'tok-viejo']);
      expect(SecureStore.setItemAsync).toHaveBeenCalledTimes(1);
      expect(enSeguro).toBe('tok-viejo');
      expect(enAsync).toBeNull();
    });

    it('al cerrar sesion se borra de los dos sitios', async () => {
      await borrarToken();

      expect(SecureStore.deleteItemAsync).toHaveBeenCalledWith(CLAVE_TOKEN_SEGURA);
      expect(AsyncStorage.removeItem).toHaveBeenCalledWith(CLAVE_TOKEN);
    });

    it('si el telefono no tiene almacen seguro, usa AsyncStorage para no dejar a nadie fuera', async () => {
      seguroDisponible(false);

      await guardarToken('tok-3');

      expect(AsyncStorage.setItem).toHaveBeenCalledWith(CLAVE_TOKEN, 'tok-3');
      expect(SecureStore.setItemAsync).not.toHaveBeenCalled();
    });
  });

  describe('en la web', () => {
    beforeEach(() => {
      ponerPlataforma('web');
      seguroDisponible(true);
    });

    it('sigue en AsyncStorage con la clave de siempre', async () => {
      await guardarToken('tok-web');
      (AsyncStorage.getItem as jest.Mock).mockResolvedValue('tok-web');

      expect(AsyncStorage.setItem).toHaveBeenCalledWith('@oh_churus_token', 'tok-web');
      await expect(leerToken()).resolves.toBe('tok-web');
      expect(SecureStore.setItemAsync).not.toHaveBeenCalled();
      expect(SecureStore.getItemAsync).not.toHaveBeenCalled();
    });

    it('cerrar sesion lo borra de AsyncStorage', async () => {
      await borrarToken();

      expect(AsyncStorage.removeItem).toHaveBeenCalledWith('@oh_churus_token');
      expect(SecureStore.deleteItemAsync).not.toHaveBeenCalled();
    });
  });
});
