/*
 * CABECERAS DE SEGURIDAD DE LA WEB (lo que sirve `serve` en el contenedor).
 *
 * serve.json trae las cabeceras fijas (cache, nosniff, sin marcos, Referer).
 * La Content-Security-Policy no puede ir fija ahi: tiene que nombrar el
 * ORIGEN DE LA API (connect-src), y ese sale de EXPO_PUBLIC_API_URL, que se
 * decide al construir la imagen. Este script la calcula y escribe el
 * serve.json final dentro de dist/.
 *
 * Uso (lo hace el Dockerfile, despues de `expo export`):
 *   node scripts/cabeceras-web.js serve.json dist/serve.json
 *
 * La politica, y por que cada cosa:
 *  - script-src 'self': solo los bundles propios de _expo/static (la
 *    plantilla public/index.html no tiene scripts en linea).
 *  - style-src 'unsafe-inline': react-native-web pinta los estilos con
 *    etiquetas <style> que crea en tiempo de ejecucion; sin esto la app sale
 *    sin estilos. Los legales (privacidad.html) tambien llevan <style>.
 *  - img-src data: blob: e font-src data:: iconos y fuentes empaquetados.
 *  - connect-src: la propia web y la API. Nada mas.
 *  - frame-ancestors 'none': nadie puede meter la app en un marco (clickjacking).
 * La prueba src/__tests__/LaWebLlevaCabecerasDeSeguridad.test.ts la vigila.
 */
const fs = require('fs');

function origenDe(url) {
  try {
    const u = new URL(url);
    return `${u.protocol}//${u.host}`;
  } catch (e) {
    return null;
  }
}

function politica(apiUrl) {
  const api = origenDe(apiUrl);
  return [
    "default-src 'self'",
    "script-src 'self'",
    "style-src 'self' 'unsafe-inline'",
    "img-src 'self' data: blob:",
    "font-src 'self' data:",
    `connect-src 'self'${api ? ' ' + api : ''}`,
    "manifest-src 'self'",
    "worker-src 'self' blob:",
    "object-src 'none'",
    "base-uri 'self'",
    "form-action 'self'",
    "frame-ancestors 'none'",
  ].join('; ');
}

/** serve.json + la CSP en la regla que aplica a todo ("**"). */
function conPolitica(config, apiUrl) {
  const copia = JSON.parse(JSON.stringify(config));
  const todo = copia.headers.find((h) => h.source === '**');
  todo.headers = todo.headers.filter((h) => h.key !== 'Content-Security-Policy');
  todo.headers.push({ key: 'Content-Security-Policy', value: politica(apiUrl) });
  return copia;
}

module.exports = { politica, conPolitica, origenDe };

if (require.main === module) {
  const [entrada = 'serve.json', salida = 'dist/serve.json'] = process.argv.slice(2);
  const apiUrl = process.env.EXPO_PUBLIC_API_URL || 'http://localhost:8820';
  const config = JSON.parse(fs.readFileSync(entrada, 'utf8'));
  fs.writeFileSync(salida, JSON.stringify(conPolitica(config, apiUrl), null, 2) + '\n');
  console.log(`CSP escrita en ${salida} (API: ${origenDe(apiUrl)})`);
}
