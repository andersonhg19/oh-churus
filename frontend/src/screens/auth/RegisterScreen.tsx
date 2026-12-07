import React, { useState } from 'react';
import { View, StyleSheet, KeyboardAvoidingView, Platform, ScrollView, TouchableOpacity } from 'react-native';
import { useTheme } from '../../contexts/ThemeContext';
import { useToast } from '../../contexts/ToastContext';
import { useAuth } from '../../contexts/AuthContext';
import AppText from '../../components/atoms/Text';
import Input from '../../components/atoms/Input';
import Button from '../../components/atoms/Button';
import { spacing } from '../../theme';
import { validateRequired, validateEmail, validatePasswordSegura } from '../../utils/validators';
import { mensajeDelServidor } from '../../utils/mensajes';
import type { NativeStackScreenProps } from '@react-navigation/native-stack';

type AuthStackParamList = {
  Login: undefined;
  Register: undefined;
  Legal: { doc: 'privacidad' | 'terminos' };
};

type Props = NativeStackScreenProps<AuthStackParamList, 'Register'>;

const RegisterScreen: React.FC<Props> = ({ navigation }) => {
  const { colors } = useTheme();
  const { showToast } = useToast();
  const { register } = useAuth();
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [loading, setLoading] = useState(false);
  /* Ley 1581: la autorizacion para tratar los datos es expresa, previa e
     informada. La casilla empieza sin marcar y el servidor tambien la exige. */
  const [acepta, setAcepta] = useState(false);
  const [errors, setErrors] = useState<{ name?: string; email?: string; password?: string; acepta?: string }>({});

  const validate = (): boolean => {
    const newErrors: { name?: string; email?: string; password?: string; acepta?: string } = {};
    const nameErr = validateRequired(name, 'Nombre');
    const emailErr = validateEmail(email);
    const passErr = validatePasswordSegura(password);
    if (nameErr) newErrors.name = nameErr;
    if (emailErr) newErrors.email = emailErr;
    if (passErr) newErrors.password = passErr;
    if (!acepta) newErrors.acepta = 'Para crear la cuenta debes aceptar la política de privacidad';
    setErrors(newErrors);
    return Object.keys(newErrors).length === 0;
  };

  const handleRegister = async () => {
    if (!validate()) return;
    setLoading(true);
    try {
      await register(name.trim(), email.trim(), password, acepta);
    } catch (err: any) {
      showToast('error', 'Error', mensajeDelServidor(err, 'No se pudo crear la cuenta'));
    } finally {
      setLoading(false);
    }
  };

  return (
    <KeyboardAvoidingView
      style={[styles.flex, { backgroundColor: colors.background }]}
      behavior={Platform.OS === 'ios' ? 'padding' : 'height'}
    >
      <ScrollView contentContainerStyle={styles.scrollContent} keyboardShouldPersistTaps="handled">
        <View
          style={styles.logoContainer}
          accessible
          accessibilityLabel="Oh Churus. Crea tu cuenta y empieza a organizar tu vida"
        >
          <AppText variant="title" style={styles.mascot}>🐿️</AppText>
          <AppText variant="title" color={colors.primary}>Oh Churus!</AppText>
          <AppText variant="caption" color={colors.textSecondary} style={styles.tagline}>
            Crea tu cuenta y empieza a organizar tu vida
          </AppText>
        </View>

        <View style={styles.form}>
          <Input
            label="Nombre"
            value={name}
            onChangeText={setName}
            placeholder="Tu nombre"
            autoComplete="name"
            returnKeyType="next"
            error={errors.name}
          />
          <Input
            label="Correo electrónico"
            value={email}
            onChangeText={setEmail}
            placeholder="tu@correo.com"
            keyboardType="email-address"
            autoComplete="email"
            autoCapitalize="none"
            returnKeyType="next"
            error={errors.email}
          />
          <Input
            label="Contraseña"
            value={password}
            onChangeText={setPassword}
            placeholder="Mínimo 8, con letras y números"
            secureTextEntry
            autoComplete="new-password"
            autoCapitalize="none"
            returnKeyType="go"
            onSubmitEditing={handleRegister}
            error={errors.password}
          />
          <View style={styles.aceptaFila}>
            <TouchableOpacity
              onPress={() => setAcepta((a) => !a)}
              style={styles.aceptaCasilla}
              accessibilityRole="checkbox"
              accessibilityState={{ checked: acepta }}
              accessibilityLabel="Autorizo el tratamiento de mis datos según la política de privacidad y acepto los términos"
            >
              <View style={[styles.casilla, { borderColor: errors.acepta ? colors.danger : colors.textSecondary, backgroundColor: acepta ? colors.primary : 'transparent' }]}>
                {acepta && <AppText variant="body" style={styles.chulo}>✓</AppText>}
              </View>
              <AppText variant="body" style={styles.flex}>
                Autorizo el tratamiento de mis datos y acepto los términos.
              </AppText>
            </TouchableOpacity>
          </View>
          <View style={styles.aceptaEnlaces}>
            <TouchableOpacity onPress={() => navigation.navigate('Legal', { doc: 'privacidad' })} accessibilityRole="link"
              accessibilityLabel="Leer la política de privacidad" style={styles.enlaceLegal}>
              <AppText variant="body" color={colors.primary}>Política de privacidad</AppText>
            </TouchableOpacity>
            <TouchableOpacity onPress={() => navigation.navigate('Legal', { doc: 'terminos' })} accessibilityRole="link"
              accessibilityLabel="Leer los términos y condiciones" style={styles.enlaceLegal}>
              <AppText variant="body" color={colors.primary}>Términos</AppText>
            </TouchableOpacity>
          </View>
          {!!errors.acepta && <AppText variant="caption" color={colors.danger}>{errors.acepta}</AppText>}
          <Button
            title="Crear cuenta"
            onPress={handleRegister}
            loading={loading}
            size="large"
            style={styles.registerBtn}
          />
        </View>

        <TouchableOpacity
          onPress={() => navigation.goBack()}
          style={styles.linkContainer}
          accessibilityRole="link"
          accessibilityLabel="¿Ya tienes cuenta? Inicia sesión"
        >
          <AppText variant="body" color={colors.textSecondary}>
            ¿Ya tienes cuenta?{' '}
          </AppText>
          <AppText variant="body" color={colors.primary}>
            Inicia sesión
          </AppText>
        </TouchableOpacity>
      </ScrollView>
    </KeyboardAvoidingView>
  );
};

const styles = StyleSheet.create({
  flex: { flex: 1 },
  scrollContent: {
    flexGrow: 1,
    justifyContent: 'center',
    padding: spacing.xl,
  },
  logoContainer: {
    alignItems: 'center',
    marginBottom: spacing.xxl,
  },
  mascot: {
    fontSize: 72,
    marginBottom: spacing.sm,
  },
  tagline: {
    marginTop: spacing.sm,
  },
  form: {
    marginBottom: spacing.lg,
  },
  aceptaFila: { marginTop: spacing.sm },
  aceptaCasilla: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm, minHeight: 44 },
  casilla: { width: 24, height: 24, borderWidth: 2, borderRadius: 6, alignItems: 'center', justifyContent: 'center' },
  chulo: { color: '#1A1405', fontWeight: '700' },
  aceptaEnlaces: { flexDirection: 'row', gap: spacing.lg, paddingLeft: 32 },
  enlaceLegal: { minHeight: 44, justifyContent: 'center' },
  registerBtn: {
    marginTop: spacing.sm,
  },
  linkContainer: {
    flexDirection: 'row',
    justifyContent: 'center',
  },
});

export default RegisterScreen;
