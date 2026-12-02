jest.mock('../scheduledService', () => ({ scheduledService: { generatePending: jest.fn() } }));
jest.mock('../budgetAllocationService', () => ({ budgetAllocationService: { copyPrevious: jest.fn() } }));

import { scheduledService } from '../scheduledService';
import { budgetAllocationService } from '../budgetAllocationService';
import { prepararElMes, _olvidarPreparacion } from '../prepararElMes';

const generar = scheduledService.generatePending as jest.Mock;
const copiar = budgetAllocationService.copyPrevious as jest.Mock;

describe('el mes arranca solo (ola 7.8)', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    _olvidarPreparacion();
    jest.spyOn(console, 'warn').mockImplementation(() => {});
  });

  it('crea los pagos del mes y copia el presupuesto en modo automatico', async () => {
    generar.mockResolvedValue({ correct: true, object: { created: [{ id: 1 }], proposals: [] } });
    copiar.mockResolvedValue({ correct: true, object: { copied: 0 } });
    await expect(prepararElMes('3', 28)).resolves.toBe(true);
    expect(generar).toHaveBeenCalledWith('3', 28);
    expect(copiar).toHaveBeenCalledWith(28, undefined, true);
  });

  it('solo una vez al dia por persona', async () => {
    generar.mockResolvedValue({ correct: true, object: { created: [] } });
    copiar.mockResolvedValue({ correct: true, object: { copied: 0 } });
    await expect(prepararElMes('3', 28)).resolves.toBe(false);
    await prepararElMes('3', 28);
    expect(generar).toHaveBeenCalledTimes(1);
    await prepararElMes('4', 28);
    expect(generar).toHaveBeenCalledTimes(2);
  });

  it('si algo falla no tumba el Inicio', async () => {
    generar.mockRejectedValue(new Error('sin red'));
    copiar.mockResolvedValue({ correct: true, object: { copied: 3 } });
    await expect(prepararElMes('3', 28)).resolves.toBe(true);
  });
});
