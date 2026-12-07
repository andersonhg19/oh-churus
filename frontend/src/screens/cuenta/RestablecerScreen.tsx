import React, { useState } from 'react';
import { ScrollView, StyleSheet } from 'react-native';
import { useTheme } from '../../contexts/ThemeContext';
import { useToast } from '../../contexts/ToastContext';
import AppText from '../../components/atoms/Text';
import Input from '../../components/atoms/Input';
import Button from '../../components/atoms/Button';
import { spacing } from '../../theme';
import { authService } from '../../services/authService';
import { validatePasswordSegura } from '../../utils/validators';
import { mensajeDelServidor } from '../../utils/mensajes';

/*
 * CREAR UNA CONTRASENA NUEVA con el codigo del correo.
 *
 * Se llega por el enlace (/restablecer?token=...) o pegando el codigo a mano
 * (en el telefono el enlace puede abrirse en el navegador y no en la app).
 */
const RestablecerScreen: React.FC<any> = ({ navigation, route }) => {
  const { colors } = useTheme();
  const { showToast } = useToast();
  const [token, setToken] = useState<string>(route?.params?.token ? String(route.params.token) : '');
  const [clave, setClave] = useState('');
  const [errores, setErrores] = useState<{ token?: string; clave?: string }>({});
  const [guardando, setGuardando] = useState(false);

  const guardar = async () => {
    const e: { token?: string; clave?: string } = {};
    if (!token.trim()) e.token = 'Pega el código que te llegó al correo';
    const errClave = validatePasswordSegura(clave);
    if (errClave) e.clave = errClave;
    setErrores(e);
    if (Object.keys(e).length) return;
    setGuardando(true);
    try {
      const r = await authService.restablecerClave(token.trim(), clave);
      if (r.correct) {
        showToast('success', 'Contraseña cambiada', 'Ya puedes entrar con la nueva.');
        navigation.navigate('Login');
      } else {
        showToast('error', 'No se pudo cambiar', r.message);
      }
    } catch (err: any) {
      showToast('error', 'No se pudo cambiar', mensajeDelServidor(err, 'El enlace no es válido o ya venció.'));
    } finally {
      setGuardando(false);
    }
  };

  return (
    <ScrollView style={{ backgroundColor: colors.background }} contentContainerStyle={styles.contenido} keyboardShouldPersistTaps="handled">
      <AppText variant="title" style={styles.titulo}>Contraseña nueva</AppText>
      <Input
        label="Código del correo"
        value={token}
        onChangeText={setToken}
        placeholder="Pega aquí el código"
        autoCapitalize="none"
        error={errores.token}
      />
      <Input
        label="Contraseña nueva"
        value={clave}
        onChangeText={setClave}
        placeholder="Mínimo 8, con letras y números"
        secureTextEntry
        autoComplete="new-password"
        autoCapitalize="none"
        returnKeyType="go"
        onSubmitEditing={guardar}
        error={errores.clave}
      />
      <Button title="Guardar contraseña" onPress={guardar} loading={guardando} size="large" style={styles.boton} />
      <Button title="Volver a entrar" variant="outline" onPress={() => navigation.navigate('Login')} style={styles.boton} />
    </ScrollView>
  );
};

const styles = StyleSheet.create({
  contenido: { flexGrow: 1, justifyContent: 'center', padding: spacing.xl },
  titulo: { marginBottom: spacing.lg },
  boton: { marginTop: spacing.sm },
});

export default RestablecerScreen;
