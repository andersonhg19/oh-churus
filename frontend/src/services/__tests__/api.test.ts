import AsyncStorage from '@react-native-async-storage/async-storage';
import api, { TOKEN_KEY } from '../api';

describe('api service', () => {
  /* La URL se lee al importar el modulo. La prueba no puede depender de lo que
     haya en el entorno (en el servidor de casa se fija un puerto muerto para no
     llamar al gateway real), asi que carga el modulo aislado en cada caso. */
  const baseConEntorno = (valor?: string): string | undefined => {
    const antes = process.env.EXPO_PUBLIC_API_URL;
    if (valor === undefined) delete process.env.EXPO_PUBLIC_API_URL;
    else process.env.EXPO_PUBLIC_API_URL = valor;
    let base: string | undefined;
    jest.isolateModules(() => { base = require('../api').default.defaults.baseURL; });
    if (antes === undefined) delete process.env.EXPO_PUBLIC_API_URL;
    else process.env.EXPO_PUBLIC_API_URL = antes;
    return base;
  };

  it('sin EXPO_PUBLIC_API_URL usa la URL local por defecto', () => {
    expect(baseConEntorno(undefined)).toBe('http://localhost:8820');
  });

  it('con EXPO_PUBLIC_API_URL usa esa URL', () => {
    expect(baseConEntorno('https://ejemplo.invalid:7001')).toBe('https://ejemplo.invalid:7001');
  });

  it('las pruebas nunca apuntan a un servidor real: jest.setup fija un puerto muerto', () => {
    expect(api.defaults.baseURL).toBe('http://127.0.0.1:1');
  });

  it('has Content-Type header set to application/json', () => {
    expect(api.defaults.headers['Content-Type']).toBe('application/json');
  });

  it('has a timeout of 15000ms', () => {
    expect(api.defaults.timeout).toBe(15000);
  });

  it('exports the correct TOKEN_KEY', () => {
    expect(TOKEN_KEY).toBe('@oh_churus_token');
  });

  it('adds Authorization header when token exists in storage', async () => {
    (AsyncStorage.getItem as jest.Mock).mockResolvedValueOnce('test-token-123');

    // Get the request interceptor and run it manually
    const interceptors = (api.interceptors.request as any).handlers;
    const requestInterceptor = interceptors[0];

    const config = {
      headers: {
        set: jest.fn(),
        get: jest.fn(),
        has: jest.fn(),
        delete: jest.fn(),
      } as any,
    };

    const result = await requestInterceptor.fulfilled(config);
    expect(result.headers.Authorization).toBe('Bearer test-token-123');
  });

  it.each([
    '/AUTH-SERVICE/oh-churus/v1/auth/login',
    '/AUTH-SERVICE/oh-churus/v1/auth/register',
    '/AUTH-SERVICE/oh-churus/v1/auth/capacidades',
    '/AUTH-SERVICE/oh-churus/v1/auth/password/forgot',
    '/AUTH-SERVICE/oh-churus/v1/auth/password/reset',
    '/AUTH-SERVICE/oh-churus/v1/auth/email/verify',
  ])('un token viejo guardado no viaja a %s (si estaba revocado, no se podria volver a entrar)', async (url) => {
    const getItem = AsyncStorage.getItem as jest.Mock;
    getItem.mockImplementation(() => Promise.resolve('token-revocado'));
    try {
      const requestInterceptor = (api.interceptors.request as any).handlers[0];
      const result = await requestInterceptor.fulfilled({ url, headers: {} as any });
      expect(result.headers.Authorization).toBeUndefined();
    } finally {
      getItem.mockImplementation(() => Promise.resolve(null));
    }
  });

  it('las rutas con sesion de auth siguen llevando el token', async () => {
    (AsyncStorage.getItem as jest.Mock).mockResolvedValueOnce('token-bueno');
    const requestInterceptor = (api.interceptors.request as any).handlers[0];
    const result = await requestInterceptor.fulfilled({
      url: '/AUTH-SERVICE/oh-churus/v1/users/delete-account', headers: {} as any,
    });
    expect(result.headers.Authorization).toBe('Bearer token-bueno');
  });

  it('does not add Authorization header when no token in storage', async () => {
    (AsyncStorage.getItem as jest.Mock).mockResolvedValueOnce(null);

    const interceptors = (api.interceptors.request as any).handlers;
    const requestInterceptor = interceptors[0];

    const config = {
      headers: {
        set: jest.fn(),
        get: jest.fn(),
        has: jest.fn(),
        delete: jest.fn(),
      } as any,
    };

    const result = await requestInterceptor.fulfilled(config);
    expect(result.headers.Authorization).toBeUndefined();
  });
});
