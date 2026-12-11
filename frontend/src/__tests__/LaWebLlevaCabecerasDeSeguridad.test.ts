/**
 * Lo que sirve la web lleva cabeceras de seguridad (serve.json + la CSP que
 * calcula scripts/cabeceras-web.js al construir la imagen).
 */
/* eslint-disable @typescript-eslint/no-var-requires */
const { politica, conPolitica } = require('../../scripts/cabeceras-web');
const serve = require('../../serve.json');

const cabecerasDeTodo = (config: any): Record<string, string> => {
  const todo = config.headers.find((h: any) => h.source === '**');
  return Object.fromEntries(todo.headers.map((h: any) => [h.key, h.value]));
};

describe('La web lleva cabeceras de seguridad', () => {
  it('serve.json trae nosniff, sin marcos y Referrer-Policy', () => {
    const h = cabecerasDeTodo(serve);
    expect(h['X-Content-Type-Options']).toBe('nosniff');
    expect(h['X-Frame-Options']).toBe('DENY');
    expect(h['Referrer-Policy']).toBeTruthy();
  });

  it('la CSP deja hablar solo con la propia web y con el origen de la API', () => {
    const csp = politica('https://casa.ejemplo.ts.net:7001/');
    expect(csp).toContain("connect-src 'self' https://casa.ejemplo.ts.net:7001");
    expect(csp).toContain("default-src 'self'");
  });

  it('la CSP no permite scripts de fuera, ni en linea, ni eval', () => {
    const csp = politica('http://localhost:8820');
    const scripts = csp.split('; ').find((d: string) => d.startsWith('script-src'));
    expect(scripts).toBe("script-src 'self'");
  });

  it('nadie puede meter la app en un marco', () => {
    expect(politica('http://localhost:8820')).toContain("frame-ancestors 'none'");
  });

  it('el serve.json final lleva la CSP sin perder las demas cabeceras ni repetirla', () => {
    const final = conPolitica(conPolitica(serve, 'http://localhost:8820'), 'https://api.ejemplo.invalid');
    const todo = final.headers.find((h: any) => h.source === '**');
    const csps = todo.headers.filter((h: any) => h.key === 'Content-Security-Policy');
    expect(csps).toHaveLength(1);
    expect(csps[0].value).toContain('https://api.ejemplo.invalid');
    expect(cabecerasDeTodo(final)['X-Frame-Options']).toBe('DENY');
    expect(cabecerasDeTodo(serve)['Content-Security-Policy']).toBeUndefined();
  });

  it('una URL de API mal escrita no rompe la politica: solo queda la propia web', () => {
    expect(politica('no es una url')).toContain("connect-src 'self'; ");
  });
});
