import React, { useState } from 'react';
import { View, StyleSheet, ScrollView, Platform } from 'react-native';
import { useTheme } from '../../contexts/ThemeContext';
import { useToast } from '../../contexts/ToastContext';
import { useAuth } from '../../contexts/AuthContext';
import AppText from '../../components/atoms/Text';
import Card from '../../components/atoms/Card';
import Button from '../../components/atoms/Button';
import PeriodNavigator from '../../components/molecules/PeriodNavigator';
import { spacing } from '../../theme';
import { getStartOfPeriod, getEndOfPeriod, navigatePeriod } from '../../utils/periodUtils';
import api from '../../services/api';
import { mensajeDelServidor } from '../../utils/mensajes';

/**
 * Devuelve el mensaje de error si la respuesta del Excel es en realidad un
 * ResultDTO en JSON; null si es el fichero de verdad.
 *
 * Se pide con responseType 'blob', asi que un fallo llega como un Blob de
 * JSON y no como un objeto: hay que leerlo para saber que es.
 */
const leerFalloEnJson = async (datos: any): Promise<string | null> => {
  if (!datos) return null;

  // Sin responseType blob (o en algunos entornos) axios ya entrega el objeto.
  if (typeof datos === 'object' && !(datos instanceof Blob) && 'correct' in datos) {
    return datos.correct ? null : datos.message || 'No se pudo exportar';
  }

  const tipo: string = datos?.type || '';
  if (!tipo.includes('json')) return null;

  try {
    const texto = typeof datos.text === 'function' ? await datos.text() : String(datos);
    const cuerpo = JSON.parse(texto);
    return cuerpo?.correct ? null : cuerpo?.message || 'No se pudo exportar';
  } catch {
    return 'No se pudo exportar';
  }
};

/*
 * Solo exporta. La importacion del CSV del banco se retiro porque nadie la
 * usaba; el nombre de la pantalla (y su ruta, ExportImport) se conserva para
 * que el menu sembrado en auth-service siga apuntando aqui.
 */
export const TIEMPO_PARA_EXPORTAR_MS = 60000;
export const ESPERA_PARA_SOLTAR_EL_ARCHIVO_MS = 60000;

const ExportImportScreen: React.FC<{ navigation?: any }> = () => {
  const { colors } = useTheme();
  const { showToast } = useToast();
  const { user } = useAuth();
  const budgetDay = user?.budgetStartDay || 1;

  const [exportPeriodStart, setExportPeriodStart] = useState(() => getStartOfPeriod(budgetDay, new Date()));
  const exportPeriodEnd = getEndOfPeriod(budgetDay, exportPeriodStart);
  const currentPeriodStart = getStartOfPeriod(budgetDay, new Date());
  const canGoNext = exportPeriodStart < currentPeriodStart;
  const [exporting, setExporting] = useState(false);

  const handleExportExcel = async () => {
    setExporting(true);
    try {
      const response = await api.post(
        '/BUDGET-SERVICE/oh-churus/v1/export/excel',
        { userId: user?.userId, budgetStartDay: budgetDay, referenceDate: exportPeriodStart },
        /* Generar el Excel tarda mas que una consulta: con los 15 s generales
           de la api, un periodo cargado podia cortarse a mitad. */
        { responseType: 'blob', timeout: TIEMPO_PARA_EXPORTAR_MS },
      );

      /* Cuando falla la generacion, el backend responde HTTP 200 con un
         ResultDTO en JSON, no con el Excel. Como es un 200, axios NO lanza y
         el catch de abajo nunca se entera: sin esta comprobacion el JSON del
         error se descargaba como "Presupuesto_....xlsx" —un fichero corrupto—
         y encima se anunciaba "Excel descargado". Se mira el tipo real de la
         respuesta antes de darla por buena. */
      const mensajeDeFallo = await leerFalloEnJson(response.data);
      if (mensajeDeFallo) {
        showToast('error', 'Error', mensajeDeFallo);
        return;
      }

      if (Platform.OS === 'web') {
        const blob = new Blob([response.data], {
          type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
        });
        const url = URL.createObjectURL(blob);
        const link = document.createElement('a');
        link.href = url;
        link.download = `Presupuesto_${exportPeriodStart}_${exportPeriodEnd}.xlsx`;
        document.body.appendChild(link);
        link.click();
        document.body.removeChild(link);
        /* Revocar enseguida cancelaba la descarga en Safari de iPhone, que la
           arranca despues del click: se suelta el archivo un rato mas tarde. */
        setTimeout(() => URL.revokeObjectURL(url), ESPERA_PARA_SOLTAR_EL_ARCHIVO_MS);
        showToast('success', 'Exportado', 'Excel descargado');
      } else {
        showToast('info', 'Info', 'Descarga disponible solo en version web');
      }
    } catch (err: any) {
      showToast('error', 'Error', mensajeDelServidor(err, 'No se pudo exportar'));
    } finally {
      setExporting(false);
    }
  };

  return (
    <ScrollView style={[styles.container, { backgroundColor: colors.background }]} contentContainerStyle={styles.content}>
      <Card style={styles.section}>
        <AppText variant="label" style={styles.sectionTitle}>Exportar a Excel</AppText>
        <AppText variant="caption" color={colors.textSecondary} style={styles.hint}>
          Selecciona el periodo y descarga tu presupuesto en Excel con fórmulas y estilos
        </AppText>
        <PeriodNavigator
          periodStart={exportPeriodStart}
          periodEnd={exportPeriodEnd}
          onPrevious={() => setExportPeriodStart(navigatePeriod(exportPeriodStart, budgetDay, 'prev').start)}
          onNext={() => setExportPeriodStart(navigatePeriod(exportPeriodStart, budgetDay, 'next').start)}
          canGoNext={canGoNext}
        />
        <Button
          title="Descargar Excel"
          accessibilityLabel="Descargar el reporte del periodo elegido en Excel"
          onPress={handleExportExcel}
          loading={exporting}
          variant="secondary"
          style={styles.actionBtn}
        />
      </Card>
    </ScrollView>
  );
};

const styles = StyleSheet.create({
  container: { flex: 1 },
  content: { padding: spacing.xl },
  section: { marginBottom: spacing.md },
  sectionTitle: { marginBottom: spacing.xs },
  hint: { marginBottom: spacing.md },
  actionBtn: { marginTop: spacing.sm },
});

export default ExportImportScreen;
