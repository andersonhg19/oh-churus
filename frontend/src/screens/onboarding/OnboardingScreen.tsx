import React, { useState } from 'react';
import { View, StyleSheet, Dimensions } from 'react-native';
import { useTheme } from '../../contexts/ThemeContext';
import AppText from '../../components/atoms/Text';
import Button from '../../components/atoms/Button';
import Icono from '../../components/atoms/Icono';
import { spacing } from '../../theme';
import AsyncStorage from '@react-native-async-storage/async-storage';

const ONBOARDING_KEY = '@oh_churus_onboarding_done';
const { width } = Dimensions.get('window');

interface OnboardingScreenProps {
  onComplete: () => void;
}

/* Lo que la app hace hoy, en cinco pasos. Antes hablaba de "salud y habitos",
   que eran de otra app, y llevaba emojis (retirados en la ola 6). */
const steps = [
  {
    icon: 'wallet',
    title: '¡Bienvenido a Oh Churus!',
    description: 'Las finanzas del hogar en un solo lugar: lo que entra, lo que sale y lo que falta pagar en cada periodo.',
  },
  {
    icon: 'list',
    title: 'Organiza por categorías',
    description: 'Cada gasto o ingreso va en una categoría: tuya o compartida con tu hogar. Así sabes en qué se va la plata.',
  },
  {
    icon: 'calendar',
    title: 'Programa tus pagos',
    description: 'El arriendo, los servicios, el sueldo o un ahorro: se programan una vez y cada periodo aparecen solos.',
  },
  {
    icon: 'check',
    title: 'Confirma cuando pagues',
    description: 'Lo programado queda por pagar. Confírmalo cuando lo pagues y ajusta el valor si cambió.',
  },
  {
    icon: 'chart',
    title: 'Mira cómo vas',
    description: 'La dona del Inicio, el presupuesto contra lo real y, si quieres, tu reporte en Excel.',
  },
];

const OnboardingScreen: React.FC<OnboardingScreenProps> = ({ onComplete }) => {
  const { colors } = useTheme();
  const [step, setStep] = useState(0);

  const handleNext = async () => {
    if (step < steps.length - 1) {
      setStep(step + 1);
    } else {
      await AsyncStorage.setItem(ONBOARDING_KEY, 'true');
      onComplete();
    }
  };

  const handleSkip = async () => {
    await AsyncStorage.setItem(ONBOARDING_KEY, 'true');
    onComplete();
  };

  const current = steps[step];

  return (
    <View style={[styles.container, { backgroundColor: colors.background }]}>
      <View
        style={styles.content}
        accessible
        accessibilityLabel={`${current.title}. ${current.description}`}
      >
        <View style={styles.icon}><Icono nombre={current.icon} color={colors.primary} tamano={72} /></View>
        <AppText variant="title" align="center" style={styles.title}>{current.title}</AppText>
        <AppText variant="body" align="center" color={colors.textSecondary} style={styles.desc}>
          {current.description}
        </AppText>
      </View>

      {/* Dots */}
      {/* Por donde vas solo se ve en el punto mas ancho: sin decirlo con
          palabras, quien no ve la pantalla no sabe cuanto le queda. */}
      <View
        style={styles.dots}
        accessible
        accessibilityLabel={`Paso ${step + 1} de ${steps.length}`}
      >
        {steps.map((_, i) => (
          <View
            key={i}
            style={[styles.dot, {
              backgroundColor: i === step ? colors.primary : colors.border,
              width: i === step ? 24 : 8,
            }]}
          />
        ))}
      </View>

      <View style={styles.actions}>
        {step < steps.length - 1 ? (
          <>
            <Button
              title="Saltar"
              accessibilityLabel="Saltar la presentación e ir a la app"
              onPress={handleSkip}
              variant="outline"
              style={styles.btn}
            />
            <Button
              title="Siguiente"
              accessibilityLabel={`Ir al paso ${step + 2} de ${steps.length}`}
              onPress={handleNext}
              style={styles.btn}
            />
          </>
        ) : (
          <Button title="Comenzar" onPress={handleNext} size="large" style={{ width: '100%' }} />
        )}
      </View>
    </View>
  );
};

export const isOnboardingDone = async (): Promise<boolean> => {
  const val = await AsyncStorage.getItem(ONBOARDING_KEY);
  return val === 'true';
};

const styles = StyleSheet.create({
  container: { flex: 1, justifyContent: 'space-between', padding: spacing.xl },
  content: { flex: 1, justifyContent: 'center', alignItems: 'center' },
  icon: { marginBottom: spacing.lg },
  title: { marginBottom: spacing.md },
  desc: { maxWidth: width * 0.8, lineHeight: 24 },
  dots: { flexDirection: 'row', justifyContent: 'center', gap: 6, marginBottom: spacing.xl },
  dot: { height: 8, borderRadius: 4 },
  actions: { flexDirection: 'row', gap: spacing.sm },
  btn: { flex: 1 },
});

export default OnboardingScreen;
