import { renderHook, act, waitFor } from '@testing-library/react-native';
import { useCarga, exigir, errorDeCarga, mensajeDeError, MENSAJE_ERROR_POR_DEFECTO, ESPERA_PARA_ATENUAR_MS } from '../useCarga';

describe('exigir', () => {
  it('devuelve el object cuando la respuesta es correcta', () => {
    expect(exigir({ correct: true, object: { list: [1] } })).toEqual({ list: [1] });
  });

  it('lanza con el message del backend cuando correct es false', () => {
    expect(() => exigir({ correct: false, message: 'No tienes permiso sobre este movimiento' }))
      .toThrow('No tienes permiso sobre este movimiento');
  });

  it('lanza con el mensaje generico cuando el backend no explica nada', () => {
    expect(() => exigir({ correct: false })).toThrow(MENSAJE_ERROR_POR_DEFECTO);
    expect(() => exigir(null)).toThrow(MENSAJE_ERROR_POR_DEFECTO);
  });
});

describe('mensajeDeError', () => {
  it('prefiere el mensaje del backend en errores de axios', () => {
    expect(mensajeDeError({ response: { data: { message: 'Token expirado' } } })).toBe('Token expirado');
  });

  it('usa el generico cuando solo hay un fallo de red', () => {
    expect(mensajeDeError(new Error('Network Error'))).toBe(MENSAJE_ERROR_POR_DEFECTO);
  });

  it('respeta el mensaje de un errorDeCarga', () => {
    expect(mensajeDeError(errorDeCarga('Periodo invalido'))).toBe('Periodo invalido');
  });
});

describe('useCarga', () => {
  it('distingue cargando, listo y error', async () => {
    let fallar = false;
    const tarea = jest.fn(async () => {
      if (fallar) throw errorDeCarga('El nucleo familiar no existe');
    });

    const { result } = renderHook(() => useCarga(tarea));
    expect(result.current.cargando).toBe(true);

    await act(async () => { await result.current.cargar(); });
    expect(result.current.cargando).toBe(false);
    expect(result.current.error).toBeNull();

    fallar = true;
    await act(async () => { await result.current.cargar(); });
    await waitFor(() => expect(result.current.error).toBe('El nucleo familiar no existe'));
    expect(result.current.cargando).toBe(false);
  });

  it('limpia el error al reintentar con exito', async () => {
    let fallar = true;
    const tarea = jest.fn(async () => {
      if (fallar) throw errorDeCarga('Backend caido');
    });

    const { result } = renderHook(() => useCarga(tarea));
    await act(async () => { await result.current.cargar(); });
    expect(result.current.error).toBe('Backend caido');

    fallar = false;
    await act(async () => { await result.current.cargar(); });
    expect(result.current.error).toBeNull();
  });

  it('refrescar no enciende el spinner de pantalla completa', async () => {
    const tarea = jest.fn(async () => {});
    const { result } = renderHook(() => useCarga(tarea));
    await act(async () => { await result.current.cargar(); });

    await act(async () => { await result.current.refrescar(); });
    expect(result.current.cargando).toBe(false);
    expect(result.current.refrescando).toBe(false);
    expect(tarea).toHaveBeenCalledTimes(2);
  });

  /* Dos toques seguidos en las flechas del periodo: la respuesta que llega de
     ultima no es la que se pidio de ultima. */
  it('una respuesta vieja que llega tarde no pisa a la nueva', async () => {
    const soltar: Array<() => void> = [];
    const escrito: string[] = [];
    let pedido = 0;
    const tarea = jest.fn(async (esVigente: () => boolean) => {
      const cual = ++pedido === 1 ? 'noviembre' : 'diciembre';
      await new Promise<void>((r) => soltar.push(r));
      if (esVigente()) escrito.push(cual);
    });
    const { result } = renderHook(() => useCarga(tarea));
    let primera: Promise<void>; let segunda: Promise<void>;
    act(() => { primera = result.current.cargar(); });
    act(() => { segunda = result.current.cargar(); });
    // Llega primero la segunda (diciembre) y despues, tarde, la primera (noviembre).
    await act(async () => { soltar[1](); await segunda; });
    expect(result.current.cargando).toBe(false);
    await act(async () => { soltar[0](); await primera; });
    expect(escrito).toEqual(['diciembre']);
    expect(result.current.cargando).toBe(false);
  });

  it('el error de una carga vieja no se pinta sobre la nueva', async () => {
    const soltar: Array<(falla: boolean) => void> = [];
    const tarea = jest.fn(async () => {
      const falla = await new Promise<boolean>((r) => soltar.push(r));
      if (falla) throw errorDeCarga('Fallo la carga vieja');
    });
    const { result } = renderHook(() => useCarga(tarea));
    let primera: Promise<void>; let segunda: Promise<void>;
    act(() => { primera = result.current.cargar(); });
    act(() => { segunda = result.current.cargar(); });
    await act(async () => { soltar[1](false); await segunda; });
    await act(async () => { soltar[0](true); await primera; });
    expect(result.current.error).toBeNull();
  });

  it('si la carga se demora avisa que esta actualizando, y una rapida no parpadea', async () => {
    jest.useFakeTimers();
    try {
      let soltar: () => void = () => {};
      const tarea = jest.fn(() => new Promise<void>((r) => { soltar = r; }));
      const { result } = renderHook(() => useCarga(tarea));
      let carga: Promise<void>;
      act(() => { carga = result.current.cargar(); });
      expect(result.current.actualizando).toBe(false);
      act(() => { jest.advanceTimersByTime(ESPERA_PARA_ATENUAR_MS + 10); });
      expect(result.current.actualizando).toBe(true);
      await act(async () => { soltar(); await carga; });
      expect(result.current.actualizando).toBe(false);

      // Una carga que responde enseguida nunca llega a encenderlo.
      act(() => { carga = result.current.cargar(); });
      await act(async () => { soltar(); await carga; });
      act(() => { jest.advanceTimersByTime(ESPERA_PARA_ATENUAR_MS * 2); });
      expect(result.current.actualizando).toBe(false);
    } finally {
      jest.useRealTimers();
    }
  });
});
