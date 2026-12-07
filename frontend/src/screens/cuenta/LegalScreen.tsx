import React from 'react';
import { ScrollView, StyleSheet, View } from 'react-native';
import { useTheme } from '../../contexts/ThemeContext';
import AppText from '../../components/atoms/Text';
import Button from '../../components/atoms/Button';
import { spacing } from '../../theme';
import { LEGALES, Bloque } from '../../legal/textos';
import { volverOInicio } from '../../navigation/linking';

/*
 * LA POLITICA DE PRIVACIDAD Y LOS TERMINOS, DENTRO DE LA APP.
 *
 * El texto no se escribe aqui: sale de documentación/legal (ver
 * scripts/generar-legales.js). Se puede abrir con o sin sesion: la casilla del
 * registro enlaza aqui antes de que exista la cuenta.
 */
type Doc = 'privacidad' | 'terminos';

const LegalScreen: React.FC<any> = ({ navigation, route }) => {
  const { colors } = useTheme();
  const doc: Doc = route?.params?.doc === 'terminos' ? 'terminos' : 'privacidad';
  const bloques: Bloque[] = LEGALES[doc];

  const volver = () => {
    if (navigation?.canGoBack?.()) navigation.goBack();
    else if (navigation?.getState?.()?.routeNames?.includes('Login')) navigation.navigate('Login');
    else volverOInicio(navigation);
  };

  return (
    <ScrollView style={{ backgroundColor: colors.background }} contentContainerStyle={styles.contenido}>
      {bloques.map((b, i) => {
        const texto = b.trozos.map((t, j) => (
          <AppText key={j} variant="body" style={t.b ? styles.negrita : undefined}>{t.t}</AppText>
        ));
        if (b.tipo === 'h1') return <AppText key={i} variant="title" style={styles.h1}>{b.trozos.map((t) => t.t).join('')}</AppText>;
        if (b.tipo === 'h2') return <AppText key={i} variant="subtitle" style={styles.h2}>{b.trozos.map((t) => t.t).join('')}</AppText>;
        if (b.tipo === 'h3') return <AppText key={i} variant="label" style={styles.h3}>{b.trozos.map((t) => t.t).join('')}</AppText>;
        if (b.tipo === 'li') {
          return (
            <View key={i} style={styles.item}>
              <AppText variant="body" color={colors.textSecondary}>•</AppText>
              <AppText variant="body" style={styles.flex}>{texto}</AppText>
            </View>
          );
        }
        return <AppText key={i} variant="body" style={styles.parrafo}>{texto}</AppText>;
      })}
      <Button title="Volver" variant="outline" onPress={volver} style={styles.volver} />
    </ScrollView>
  );
};

const styles = StyleSheet.create({
  contenido: { padding: spacing.xl, paddingBottom: 48, maxWidth: 760, width: '100%', alignSelf: 'center' },
  h1: { marginBottom: spacing.md },
  h2: { marginTop: spacing.lg, marginBottom: spacing.sm },
  h3: { marginTop: spacing.md, marginBottom: spacing.xs },
  parrafo: { marginBottom: spacing.sm, lineHeight: 22 },
  item: { flexDirection: 'row', gap: 8, marginBottom: spacing.xs, paddingLeft: spacing.sm },
  flex: { flex: 1, lineHeight: 22 },
  negrita: { fontWeight: '700' },
  volver: { marginTop: spacing.lg },
});

export default LegalScreen;
