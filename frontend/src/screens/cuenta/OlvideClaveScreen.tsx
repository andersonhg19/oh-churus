import React, { useState } from 'react';
import { ScrollView, StyleSheet } from 'react-native';
import { useTheme } from '../../contexts/ThemeContext';
import { useToast } from '../../contexts/ToastContext';
import AppText from '../../components/atoms/Text';
import Input from '../../components/atoms/Input';
import Button from '../../components/atoms/Button';
import { spacing } from '../../theme';
import { authService } from '../../services/authService';
import { validateEmail } from '../../utils/validators';
import { mensajeDelServidor } from '../../utils/mensajes';

/*
 * OLVIDE MI CONTRASENA.
 *
 * Se pide el correo y el servidor manda un enlace de un solo uso (30 min). La
 * respuesta es la misma exista o no la cuenta: la pantalla no delata quien
 * esta registrado. Solo se llega aqui si la instalacion tiene correo saliente.
 */
const OlvideClaveScreen: React.FC<any> = ({ navigation }) => {
  const { colors } = useTheme();
  const { showToast } = useToast();
  const [email, setEmail] = useState('');
  const [error, setError] = useState<string | undefined>();
  const [enviando, setEnviando] = useState(false);
  const [enviado, setEnviado] = useState(false);

  const enviar = async () => {
    const e = validateEmail(email);
    setError(e || undefined);
    if (e) return;
    setEnviando(true);
    try {
      const r = await authService.olvideMiClave(email.trim());
      if (r.correct) setEnviado(true);
      else showToast('error', 'No se pudo enviar', r.message);
    } catch (err: any) {
      showToast('error', 'No se pudo enviar', mensajeDelServidor(err, 'Inténtalo más tarde.'));
    } finally {
      setEnviando(false);
    }
  };

  return (
    <ScrollView style={{ backgroundColor: colors.background }} contentContainerStyle={styles.contenido} keyboardShouldPersistTaps="handled">
      <AppText variant="title" style={styles.titulo}>¿Olvidaste tu contraseña?</AppText>
      {enviado ? (
        <>
          <AppText variant="body" color={colors.textSecondary} style={styles.texto}>
            Si hay una cuenta con ese correo, te llegó un enlace para crear una contraseña nueva. Vence en 30 minutos y sirve una sola vez. Revisa también la carpeta de spam.
          </AppText>
          <Button title="Ya tengo el código" onPress={() => navigation.navigate('Restablecer')} style={styles.boton} />
        </>
      ) : (
        <>
          <AppText variant="body" color={colors.textSecondary} style={styles.texto}>
            Escribe el correo de tu cuenta y te mandamos un enlace para crear una contraseña nueva.
          </AppText>
          <Input
            label="Correo electrónico"
            value={email}
            onChangeText={setEmail}
            placeholder="tu@correo.com"
            keyboardType="email-address"
            autoComplete="email"
            autoCapitalize="none"
            returnKeyType="send"
            onSubmitEditing={enviar}
            error={error}
          />
          <Button title="Enviar enlace" onPress={enviar} loading={enviando} size="large" style={styles.boton} />
        </>
      )}
      <Button title="Volver a entrar" variant="outline" onPress={() => navigation.navigate('Login')} style={styles.boton} />
    </ScrollView>
  );
};

const styles = StyleSheet.create({
  contenido: { flexGrow: 1, justifyContent: 'center', padding: spacing.xl },
  titulo: { marginBottom: spacing.md },
  texto: { marginBottom: spacing.lg },
  boton: { marginTop: spacing.sm },
});

export default OlvideClaveScreen;
