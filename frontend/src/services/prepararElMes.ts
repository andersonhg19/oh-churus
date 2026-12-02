import { scheduledService } from './scheduledService';
import { budgetAllocationService } from './budgetAllocationService';
import { fechaLocalISO } from '../utils/format';

/*
 * El mes arranca solo (ola 7.8). Antes, los pagos programados del mes solo se
 * creaban al abrir la pantalla de Programados, y el presupuesto solo con el
 * boton "Copiar del anterior": el 1 de diciembre no aparecio nada por
 * confirmar y el periodo quedo sin presupuesto.
 *
 * Ahora, la primera vez que se abre el Inicio cada dia:
 *  - se crean los pendientes de los programados (idempotente en el servidor:
 *    nunca duplica, y lo borrado no vuelve);
 *  - si el periodo no tiene presupuesto en una categoria, se copia el del
 *    anterior ajustado a los programados, sin reponer lo que se borro a
 *    proposito este mes.
 * Si algo falla, el Inicio sigue: es una ayuda, no un requisito.
 */
let hechoPara: string | null = null;

/** Devuelve true si creo o copio algo (para volver a traer las cifras). */
export const prepararElMes = async (userId: string, corte: number): Promise<boolean> => {
  const clave = `${userId}|${corte}|${fechaLocalISO()}`;
  if (hechoPara === clave) return false;
  hechoPara = clave;
  const [pagos, presupuesto] = await Promise.allSettled([
    (async () => scheduledService.generatePending(userId, corte))(),
    (async () => budgetAllocationService.copyPrevious(corte, undefined, true))(),
  ]);
  let cambio = false;
  if (pagos.status === 'fulfilled' && pagos.value?.correct) {
    cambio = (pagos.value.object?.created?.length || 0) > 0;
  } else {
    console.warn('No se pudieron crear los pagos del mes', pagos.status === 'rejected' ? pagos.reason : pagos.value?.message);
  }
  if (presupuesto.status === 'fulfilled' && presupuesto.value?.correct) {
    cambio = cambio || (presupuesto.value.object?.copied || 0) > 0;
  } else {
    console.warn('No se pudo copiar el presupuesto', presupuesto.status === 'rejected' ? presupuesto.reason : presupuesto.value?.message);
  }
  return cambio;
};

/** Solo para pruebas: olvidar que ya se preparo hoy. */
export const _olvidarPreparacion = () => { hechoPara = null; };
