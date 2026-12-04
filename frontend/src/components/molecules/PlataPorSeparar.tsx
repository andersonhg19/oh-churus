import React from 'react';
import { View, StyleSheet, TouchableOpacity } from 'react-native';
import AppText from '../atoms/Text';
import { useTheme } from '../../contexts/ThemeContext';
import { CategoriaDelPeriodo, ElementoDelPlan } from '../../services/estadoService';
import { formatCurrency } from '../../utils/format';

/*
 * Ola 7.13 · PLATA POR SEPARAR en "Por pagar": el mercado, el carro, las
 * mascotas. No se pagan (no tienen "pagado"): se van gastando con las compras
 * de su categoria. Por eso "quedan X de Y" es de la CATEGORIA (una compra de
 * mercado no dice de la parte de quien salio) y debajo va lo que pone cada uno,
 * que es lo que se toca para ajustar UN mes.
 */
export interface BolsaElegida {
  categoria: CategoriaDelPeriodo;
  item: ElementoDelPlan;
}

interface Props {
  categorias: CategoriaDelPeriodo[];
  /** Solo las bolsas en las que pone esta persona; null = las de todos. */
  persona: number | null;
  nombreDe: (userId: number) => string | undefined;
  onTocar: (b: BolsaElegida) => void;
}

export const bolsasDe = (c: CategoriaDelPeriodo) => (c.items || []).filter((i) => i.kind === 'PROVISION');

const PlataPorSeparar: React.FC<Props> = ({ categorias, persona, nombreDe, onTocar }) => {
  const { colors } = useTheme();
  const conBolsa = categorias.filter((c) => {
    const bolsas = bolsasDe(c);
    if (bolsas.length === 0) return false;
    return persona == null || bolsas.some((i) => String(i.payerUserId) === String(persona));
  });
  if (conBolsa.length === 0) return null;

  return (
    <View style={styles.seccion} testID="plata-por-separar">
      <AppText variant="subtitle" style={{ marginBottom: 2 }}>Plata por separar</AppText>
      <AppText variant="caption" color={colors.textSecondary} style={{ marginBottom: 8 }}>
        Se va gastando con las compras de su categoría. Toca una para cambiarla solo este mes.
      </AppText>
      {conBolsa.map((c) => {
        const total = c.provision || 0;
        const queda = c.provisionLeft || 0;
        const pasado = c.provisionOver || 0;
        const usado = total > 0 ? Math.min(1, Math.max(0, (total - queda) / total)) : 0;
        return (
          <View key={c.categoryId} style={[styles.tarjeta, { borderColor: colors.border }]}
            accessibilityLabel={`${c.categoryName}: ${pasado > 0 ? `pasado por ${formatCurrency(pasado)}` : `quedan ${formatCurrency(queda)} de ${formatCurrency(total)}`}`}>
            <View style={styles.fila}>
              <AppText variant="body" style={{ fontWeight: '700', flex: 1 }} numberOfLines={1}>{c.categoryName}</AppText>
              <AppText variant="caption" testID={`bolsa-${c.categoryId}`}
                style={{ fontWeight: '700', color: pasado > 0 ? colors.expense : colors.textSecondary }}>
                {pasado > 0 ? `pasado por ${formatCurrency(pasado)}` : `quedan ${formatCurrency(queda)} de ${formatCurrency(total)}`}
              </AppText>
            </View>
            <View style={[styles.barra, { backgroundColor: colors.surfaceLight }]}>
              <View style={{ width: `${Math.round(usado * 100)}%`, height: '100%', borderRadius: 3,
                backgroundColor: pasado > 0 ? colors.expense : colors.primary }} />
            </View>
            {bolsasDe(c).map((i) => {
              const quien = i.payerName || nombreDe(i.payerUserId) || 'otra persona';
              const noAplica = (i.amount || 0) === 0;
              const nota = noAplica ? 'no aplica este mes'
                : i.adjusted ? `este mes · de siempre ${formatCurrency(i.baseAmount || 0)}` : '';
              return (
                <TouchableOpacity key={`${i.scheduledMovementId}-${i.periodKey}`} style={styles.parte}
                  onPress={() => onTocar({ categoria: c, item: i })} accessibilityRole="button"
                  accessibilityLabel={`${i.name}, pone ${quien} ${formatCurrency(i.amount || 0)}${nota ? `, ${nota}` : ''}. Cambiar solo este mes`}>
                  <View style={{ flex: 1, minWidth: 0 }}>
                    <AppText variant="caption" numberOfLines={1}>{i.name} · {quien}</AppText>
                    {!!nota && <AppText variant="caption" color={i.adjusted ? colors.primary : colors.textSecondary}>{nota}</AppText>}
                  </View>
                  <AppText variant="caption" style={{ fontWeight: '700', textDecorationLine: noAplica ? 'line-through' : 'none' }}>
                    {formatCurrency(noAplica ? i.baseAmount || 0 : i.amount || 0)}
                  </AppText>
                </TouchableOpacity>
              );
            })}
          </View>
        );
      })}
    </View>
  );
};

const styles = StyleSheet.create({
  seccion: { marginTop: 20 },
  tarjeta: { borderWidth: 1, borderRadius: 14, padding: 12, marginBottom: 10, gap: 6 },
  fila: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  barra: { height: 6, borderRadius: 3, overflow: 'hidden' },
  parte: { flexDirection: 'row', alignItems: 'center', gap: 8, minHeight: 44 },
});

export default PlataPorSeparar;
