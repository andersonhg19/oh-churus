/*
 * La politica de privacidad y los terminos tienen UNA fuente: el Markdown de
 * documentación/legal. La pantalla de la app (src/legal/textos.ts) y las
 * paginas de la web (public/privacidad.html, public/terminos.html) se generan
 * de ahi. Si alguien cambia el Markdown y no regenera, la app y la web dirian
 * cosas distintas de lo publicado: esta prueba se pone roja.
 *
 * Arreglo: cd frontend && node scripts/generar-legales.js
 */
import fs from 'fs';
import path from 'path';

// eslint-disable-next-line @typescript-eslint/no-var-requires
const { generar, bloques, RAIZ } = require('../../../scripts/generar-legales');

const sinCR = (t: string) => t.replace(/\r\n/g, '\n');

describe('Los textos legales estan al dia con documentación/legal', () => {
  it('la app y la web dicen exactamente lo que dice el Markdown', () => {
    const esperado: Record<string, string> = generar();
    for (const [rel, contenido] of Object.entries(esperado)) {
      const enDisco = sinCR(fs.readFileSync(path.join(RAIZ, rel), 'utf8'));
      expect({ archivo: rel, igual: enDisco === sinCR(contenido) }).toEqual({ archivo: rel, igual: true });
    }
  });

  it('no queda ningun dato real: los datos del responsable van como [MARCADORES]', () => {
    const { LEGALES } = require('../textos');
    const texto = JSON.stringify(LEGALES);
    expect(texto).toContain('[CORREO DE CONTACTO]');
    expect(texto).not.toMatch(/[A-Za-z0-9._%+-]+@(?!ohchurus\.com)[A-Za-z0-9.-]+\.[a-z]{2,}/);
  });

  it('el Markdown se lee como bloques: titulos, parrafos, listas y negritas', () => {
    expect(bloques('# Titulo\n\n## Uno\nTexto con **negrita**.\n- item')).toEqual([
      { tipo: 'h1', trozos: [{ t: 'Titulo' }] },
      { tipo: 'h2', trozos: [{ t: 'Uno' }] },
      { tipo: 'p', trozos: [{ t: 'Texto con ' }, { t: 'negrita', b: true }, { t: '.' }] },
      { tipo: 'li', trozos: [{ t: 'item' }] },
    ]);
  });
});
