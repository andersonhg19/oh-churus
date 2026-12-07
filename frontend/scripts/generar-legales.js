/*
 * GENERA LOS TEXTOS LEGALES DE LA APP Y DE LA WEB A PARTIR DE UNA SOLA FUENTE.
 *
 * La politica de privacidad y los terminos se escriben UNA vez, en Markdown,
 * en documentación/legal/. De ahi salen:
 *   - src/legal/textos.ts: los bloques que pinta la pantalla Legal de la app;
 *   - public/privacidad.html y public/terminos.html: las paginas que se sirven
 *     tal cual en la web (Google Play y App Store piden una URL publica).
 *
 * Uso (desde frontend/):  node scripts/generar-legales.js
 * La prueba src/legal/__tests__/LosLegalesEstanAlDia.test.ts falla si alguien
 * cambia el Markdown y no vuelve a generar.
 *
 * El Markdown es a proposito minimo: "# ", "## ", "### ", parrafos de una
 * linea, listas "- " de un nivel y **negritas**.
 */
const fs = require('fs');
const path = require('path');

const RAIZ = path.resolve(__dirname, '..');
const FUENTE = path.resolve(RAIZ, '..', 'documentación', 'legal');

const DOCUMENTOS = [
  { clave: 'privacidad', archivo: 'politica-de-privacidad.md', html: 'privacidad.html' },
  { clave: 'terminos', archivo: 'terminos-y-condiciones.md', html: 'terminos.html' },
];

/** "a **b** c" -> [{t:'a '},{t:'b',b:true},{t:' c'}] */
function trozos(linea) {
  const partes = linea.split('**');
  return partes
    .map((t, i) => (i % 2 === 1 ? { t, b: true } : { t }))
    .filter((p) => p.t.length > 0);
}

/** Markdown -> bloques { tipo: 'h1'|'h2'|'h3'|'p'|'li', trozos } */
function bloques(markdown) {
  const salida = [];
  for (const cruda of markdown.replace(/\r\n/g, '\n').split('\n')) {
    const linea = cruda.trim();
    if (!linea) continue;
    let m;
    if ((m = /^(#{1,3}) (.*)$/.exec(linea))) {
      salida.push({ tipo: 'h' + m[1].length, trozos: trozos(m[2]) });
    } else if ((m = /^- (.*)$/.exec(linea))) {
      salida.push({ tipo: 'li', trozos: trozos(m[1]) });
    } else {
      salida.push({ tipo: 'p', trozos: trozos(linea) });
    }
  }
  return salida;
}

function escapar(t) {
  return t.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
}

function enHtml(trozosDeLinea) {
  return trozosDeLinea.map((p) => (p.b ? `<strong>${escapar(p.t)}</strong>` : escapar(p.t))).join('');
}

function pagina(bs) {
  const titulo = bs.length && bs[0].tipo === 'h1' ? bs[0].trozos.map((p) => p.t).join('') : 'Oh Churus';
  const cuerpo = [];
  let enLista = false;
  for (const b of bs) {
    if (b.tipo === 'li' && !enLista) { cuerpo.push('<ul>'); enLista = true; }
    if (b.tipo !== 'li' && enLista) { cuerpo.push('</ul>'); enLista = false; }
    const etiqueta = b.tipo === 'li' ? 'li' : b.tipo;
    cuerpo.push(`<${etiqueta}>${enHtml(b.trozos)}</${etiqueta}>`);
  }
  if (enLista) cuerpo.push('</ul>');
  return [
    '<!DOCTYPE html>',
    '<!-- GENERADO por frontend/scripts/generar-legales.js desde documentación/legal. No editar a mano. -->',
    '<html lang="es">',
    '<head>',
    '<meta charset="utf-8" />',
    '<meta name="viewport" content="width=device-width, initial-scale=1" />',
    `<title>${escapar(titulo)}</title>`,
    '<style>',
    'body{font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;line-height:1.6;max-width:720px;margin:0 auto;padding:24px;color:#1A1A2E;background:#fff}',
    'h1{font-size:28px}h2{font-size:22px;margin-top:32px}h3{font-size:18px}li{margin:4px 0}',
    '@media (prefers-color-scheme:dark){body{color:#EDEDF2;background:#1A1A2E}}',
    '</style>',
    '</head>',
    '<body>',
    ...cuerpo,
    '</body>',
    '</html>',
    '',
  ].join('\n');
}

function modulo(todos) {
  return [
    '/* GENERADO por frontend/scripts/generar-legales.js desde documentación/legal.',
    '   No editar a mano: cambia el Markdown y vuelve a generar. */',
    '',
    "export type TipoDeBloque = 'h1' | 'h2' | 'h3' | 'p' | 'li';",
    'export interface Trozo { t: string; b?: boolean }',
    'export interface Bloque { tipo: TipoDeBloque; trozos: Trozo[] }',
    '',
    `export const LEGALES: Record<'privacidad' | 'terminos', Bloque[]> = ${JSON.stringify(todos, null, 2)};`,
    '',
  ].join('\n');
}

/** Lo que deberia haber en disco: { rutaRelativaAFrontend: contenido } */
function generar() {
  const todos = {};
  const archivos = {};
  for (const d of DOCUMENTOS) {
    const bs = bloques(fs.readFileSync(path.join(FUENTE, d.archivo), 'utf8'));
    todos[d.clave] = bs;
    archivos[path.join('public', d.html)] = pagina(bs);
  }
  archivos[path.join('src', 'legal', 'textos.ts')] = modulo(todos);
  return archivos;
}

module.exports = { generar, bloques, trozos, RAIZ };

if (require.main === module) {
  for (const [rel, contenido] of Object.entries(generar())) {
    fs.writeFileSync(path.join(RAIZ, rel), contenido, 'utf8');
    console.log('escrito', rel);
  }
}
