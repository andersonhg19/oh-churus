import { Platform } from 'react-native';
import AsyncStorage from '@react-native-async-storage/async-storage';
import * as SecureStore from 'expo-secure-store';

/**
 * Donde se guarda el token de la sesion.
 *
 * - En el TELEFONO (Android/iOS): en el almacen cifrado del sistema
 *   (Keychain / Keystore) con expo-secure-store. Antes iba en AsyncStorage,
 *   que es un archivo sin cifrar: con una copia de seguridad del telefono o
 *   un equipo rooteado se podia leer y reutilizar (plan-a-tope T3).
 * - En la WEB: igual que siempre, en AsyncStorage (localStorage). El navegador
 *   no tiene un almacen cifrado al que llegue JavaScript, y mantener la misma
 *   clave hace que nadie pierda la sesion al desplegar.
 *
 * Si el telefono no ofrece almacen seguro (isAvailableAsync() = false) se usa
 * AsyncStorage, para no dejar a nadie sin poder entrar.
 *
 * Solo el TOKEN va aqui. Los datos de la persona (nombre, dia de corte) no son
 * secretos y siguen en AsyncStorage.
 */

/** La clave de siempre (web y AsyncStorage). */
export const CLAVE_TOKEN = '@oh_churus_token';
/** SecureStore no admite "@" en las claves: solo letras, numeros, ".", "-" y "_". */
export const CLAVE_TOKEN_SEGURA = 'oh_churus_token';

let seguroDisponible: Promise<boolean> | null = null;

const usaAlmacenSeguro = (): Promise<boolean> => {
  if (Platform.OS === 'web') return Promise.resolve(false);
  if (!seguroDisponible) {
    seguroDisponible = SecureStore.isAvailableAsync().catch(() => false);
  }
  return seguroDisponible;
};

/* La mudanza en curso. Al abrir la app salen varias peticiones a la vez y
   cada una lee el token: sin esto, una podia encontrar el almacen seguro
   todavia vacio y AsyncStorage ya borrado por otra, salir sin token y cerrar
   la sesion ("SIN_SESION"). */
let mudanza: Promise<string | null> | null = null;

const mudarTokenViejo = async (): Promise<string | null> => {
  const yaMudado = await SecureStore.getItemAsync(CLAVE_TOKEN_SEGURA);
  if (yaMudado) return yaMudado;
  const viejo = await AsyncStorage.getItem(CLAVE_TOKEN);
  if (viejo) {
    await SecureStore.setItemAsync(CLAVE_TOKEN_SEGURA, viejo);
    await AsyncStorage.removeItem(CLAVE_TOKEN);
  }
  return viejo;
};

export const leerToken = async (): Promise<string | null> => {
  if (!(await usaAlmacenSeguro())) {
    return AsyncStorage.getItem(CLAVE_TOKEN);
  }
  const token = await SecureStore.getItemAsync(CLAVE_TOKEN_SEGURA);
  if (token) return token;
  /* Una instalacion de antes de este cambio lo tenia en AsyncStorage: se
     muda al almacen seguro una vez y se borra de donde estaba, sin cerrar la
     sesion. Las lecturas simultaneas esperan a la misma mudanza. */
  if (!mudanza) {
    mudanza = mudarTokenViejo().finally(() => { mudanza = null; });
  }
  return mudanza;
};

export const guardarToken = async (token: string): Promise<void> => {
  if (!(await usaAlmacenSeguro())) {
    await AsyncStorage.setItem(CLAVE_TOKEN, token);
    return;
  }
  await SecureStore.setItemAsync(CLAVE_TOKEN_SEGURA, token);
};

export const borrarToken = async (): Promise<void> => {
  if (!(await usaAlmacenSeguro())) {
    await AsyncStorage.removeItem(CLAVE_TOKEN);
    return;
  }
  /* Tambien la copia vieja, por si quedo alguna. */
  await Promise.all([
    SecureStore.deleteItemAsync(CLAVE_TOKEN_SEGURA),
    AsyncStorage.removeItem(CLAVE_TOKEN),
  ]);
};

/** Solo para las pruebas: olvida si el almacen seguro estaba disponible. */
export const __reiniciarParaPruebas = () => {
  seguroDisponible = null;
  mudanza = null;
};
