import { useCallback, useEffect, useRef, useState } from 'react';

/*
 * Tres estados, no dos.
 *
 * La auditoria encontro 8 catch vacios y 12 comprobaciones de res.correct sin
 * rama else. Con eso, token caducado, backend caido, permiso denegado y "aun no
 * tienes datos" terminaban pintando EXACTAMENTE el mismo pixel: la pantalla
 * vacia. El usuario no podia distinguir un fallo de una lista sin registros, y
 * por eso la app "se sentia inestable".
 *
 * Este hook obliga a separar cargando / listo / error, y a que el error traiga
 * el mensaje que el backend ya se molesto en calcular.
 */

export const MENSAJE_ERROR_POR_DEFECTO = 'Error al cargar datos. Intenta de nuevo.';

const MARCA_ERROR_DE_CARGA = '__esErrorDeCarga';

/** Convierte un mensaje del backend en una excepcion reconocible por useCarga. */
export const errorDeCarga = (mensaje?: string): Error =>
  Object.assign(new Error(mensaje?.trim() || MENSAJE_ERROR_POR_DEFECTO), {
    [MARCA_ERROR_DE_CARGA]: true,
  });

interface RespuestaBackend<T> {
  correct: boolean;
  message?: string;
  object?: T;
}

/**
 * Devuelve el object de una respuesta correcta y lanza con el message del
 * backend cuando correct es false. Sustituye al `if (res.correct)` suelto, que
 * al no tener else dejaba la pantalla en su estado inicial y silenciaba la
 * unica explicacion disponible.
 */
export function exigir<T>(res: RespuestaBackend<T> | null | undefined): T | undefined {
  if (!res || !res.correct) {
    throw errorDeCarga(res?.message);
  }
  return res.object;
}

/** Saca el texto mas util disponible: el nuestro, el del backend, o el generico. */
export function mensajeDeError(err: any): string {
  if (err && err[MARCA_ERROR_DE_CARGA] && typeof err.message === 'string') {
    return err.message;
  }
  const delBackend = err?.response?.data?.message;
  if (typeof delBackend === 'string' && delBackend.trim()) {
    return delBackend;
  }
  return MENSAJE_ERROR_POR_DEFECTO;
}

export interface Carga {
  cargando: boolean;
  refrescando: boolean;
  /**
   * La carga lleva un rato y en pantalla siguen los datos de antes (otro
   * periodo, otra persona). Sirve para atenuarlos: asi nadie lee las cifras de
   * noviembre bajo el encabezado de diciembre. Tarda un poco en encenderse para
   * que una recarga rapida no parpadee.
   */
  actualizando: boolean;
  error: string | null;
  /** Carga con spinner: primera entrada, cambio de filtro o reintento. */
  cargar: () => Promise<void>;
  /** Carga sin spinner de pantalla completa: pull to refresh. */
  refrescar: () => Promise<void>;
}

/** Dice si la carga que hizo la pregunta sigue siendo la ultima que se pidio. */
export type EsVigente = () => boolean;

export const ESPERA_PARA_ATENUAR_MS = 300;

/*
 * Solo manda la ULTIMA carga. Con dos toques seguidos en las flechas del
 * periodo salen dos peticiones, y la que llegue de ultima no tiene por que ser
 * la que se pidio de ultima: la respuesta vieja pisaba a la nueva y quedaban
 * las cifras de un periodo bajo el encabezado de otro. La tarea recibe
 * `esVigente` para no escribir su estado si ya la reemplazo otra carga, y el
 * hook tampoco apaga el "cargando" ni pinta el error de una carga vieja.
 */
export function useCarga(tarea: (esVigente: EsVigente) => Promise<void>): Carga {
  const [cargando, setCargando] = useState(true);
  const [refrescando, setRefrescando] = useState(false);
  const [actualizando, setActualizando] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const turno = useRef(0);
  const reloj = useRef<ReturnType<typeof setTimeout> | null>(null);
  const vivo = useRef(true);

  useEffect(() => {
    vivo.current = true;
    return () => {
      vivo.current = false;
      if (reloj.current) clearTimeout(reloj.current);
    };
  }, []);

  const correr = useCallback(
    async (esRefresco: boolean) => {
      const mio = ++turno.current;
      const esVigente = () => vivo.current && turno.current === mio;
      if (esRefresco) setRefrescando(true);
      else setCargando(true);
      setError(null);
      if (reloj.current) clearTimeout(reloj.current);
      reloj.current = setTimeout(() => { if (esVigente()) setActualizando(true); }, ESPERA_PARA_ATENUAR_MS);
      try {
        await tarea(esVigente);
      } catch (err) {
        if (esVigente()) setError(mensajeDeError(err));
      } finally {
        if (esVigente()) {
          if (reloj.current) clearTimeout(reloj.current);
          reloj.current = null;
          setCargando(false);
          setRefrescando(false);
          setActualizando(false);
        }
      }
    },
    [tarea],
  );

  const cargar = useCallback(() => correr(false), [correr]);
  const refrescar = useCallback(() => correr(true), [correr]);

  return { cargando, refrescando, actualizando, error, cargar, refrescar };
}
