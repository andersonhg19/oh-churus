/*
 * Un solo tope para las listas que se piden enteras (categorias, programados).
 *
 * Antes cada pantalla pedia lo suyo: 50 programados en una, 100 categorias en
 * otra, 200 o 500 en las demas, y nadie miraba si quedaban mas paginas. El
 * programado 51 o la categoria 101 desaparecian sin aviso. Un hogar no llega ni
 * cerca de este tope; si algun dia lo pasa, `hayMasDe` lo dice en vez de callar.
 */
export const TOPE_DE_LISTA = 500;

interface Paginada {
  totalPage?: number;
}

/** true si el servidor dice que hay mas paginas que la que se trajo. */
export const hayMasDe = (pagina: Paginada | null | undefined): boolean =>
  !!pagina && typeof pagina.totalPage === 'number' && pagina.totalPage > 1;

export const AVISO_LISTA_INCOMPLETA = `Hay más de ${TOPE_DE_LISTA} y solo se muestran los primeros ${TOPE_DE_LISTA}.`;
