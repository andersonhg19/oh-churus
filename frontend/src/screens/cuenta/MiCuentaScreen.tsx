import React, { useCallback, useState } from 'react';
import { Modal, ScrollView, StyleSheet, View } from 'react-native';
import { useFocusEffect } from '@react-navigation/native';
import { useTheme } from '../../contexts/ThemeContext';
import { useToast } from '../../contexts/ToastContext';
import { useAuth } from '../../contexts/AuthContext';
import AppText from '../../components/atoms/Text';
import Card from '../../components/atoms/Card';
import Input from '../../components/atoms/Input';
import Button from '../../components/atoms/Button';
import { spacing } from '../../theme';
import { authService } from '../../services/authService';
import { useCapacidades } from '../../hooks/useCapacidades';
import { validateEmail, validateRequired } from '../../utils/validators';
import { mensajeDelServidor } from '../../utils/mensajes';

/*
 * MI CUENTA Y MIS DATOS (Ley 1581: consultar, rectificar y suprimir).
 *
 * - Rectificar: nombre y correo.
 * - Consultar: descargar todo a Excel (Exportar) y leer la politica.
 * - Suprimir: borrar la cuenta. Solo si la instalacion lo tiene encendido, y
 *   con doble confirmacion: la contrasena y escribir BORRAR. Lo compartido del
 *   hogar no se le quita a la otra persona (lo explica el aviso).
 */
export const PALABRA_PARA_BORRAR = 'BORRAR';

const MiCuentaScreen: React.FC<any> = ({ navigation }) => {
  const { colors } = useTheme();
  const { showToast } = useToast();
  const { user, updateUser, logout } = useAuth();
  const capacidades = useCapacidades();

  const [nombre, setNombre] = useState(user?.name || '');
  const [correo, setCorreo] = useState(user?.email || '');
  const [errores, setErrores] = useState<{ nombre?: string; correo?: string }>({});
  const [guardando, setGuardando] = useState(false);
  const [verificado, setVerificado] = useState<boolean | null>(null);
  const [enviando, setEnviando] = useState(false);

  const [borrando, setBorrando] = useState(false);
  const [claveBorrar, setClaveBorrar] = useState('');
  const [palabra, setPalabra] = useState('');
  const [enCurso, setEnCurso] = useState(false);

  const traer = useCallback(() => {
    if (!user) return;
    authService.getUser(user.userId)
      .then((r) => { if (r.correct && r.object) setVerificado(!!r.object.emailVerified); })
      .catch(() => setVerificado(null));
  }, [user]);
  useFocusEffect(traer);

  const guardar = async () => {
    const e: { nombre?: string; correo?: string } = {};
    const n = validateRequired(nombre, 'Nombre');
    const c = validateEmail(correo);
    if (n) e.nombre = n;
    if (c) e.correo = c;
    setErrores(e);
    if (Object.keys(e).length || !user) return;
    setGuardando(true);
    try {
      const r = await authService.updateUser({ id: user.userId, name: nombre.trim(), email: correo.trim(), budgetStartDay: user.budgetStartDay } as any);
      if (r.correct) {
        const cambioElCorreo = correo.trim().toLowerCase() !== (user.email || '').toLowerCase();
        await updateUser({ name: nombre.trim(), email: correo.trim() });
        if (cambioElCorreo) setVerificado(false);
        showToast('success', 'Datos guardados');
      } else {
        showToast('error', 'No se pudo guardar', r.message);
      }
    } catch (err: any) {
      showToast('error', 'No se pudo guardar', mensajeDelServidor(err, 'Inténtalo de nuevo.'));
    } finally {
      setGuardando(false);
    }
  };

  const reenviar = async () => {
    setEnviando(true);
    try {
      const r = await authService.enviarVerificacion();
      if (r.correct) showToast('success', 'Revisa tu correo', 'Te mandamos un enlace para confirmarlo.');
      else showToast('error', 'No se pudo enviar', r.message);
    } catch (err: any) {
      showToast('error', 'No se pudo enviar', mensajeDelServidor(err, 'Inténtalo más tarde.'));
    } finally {
      setEnviando(false);
    }
  };

  const puedeBorrar = claveBorrar.length > 0 && palabra.trim().toUpperCase() === PALABRA_PARA_BORRAR;

  const borrarCuenta = async () => {
    if (!puedeBorrar || enCurso) return;
    setEnCurso(true);
    try {
      const r = await authService.borrarMiCuenta(claveBorrar, palabra.trim());
      if (r.correct) {
        setBorrando(false);
        showToast('success', 'Cuenta borrada', 'Tus datos se borraron. Gracias por usar Oh Churus.');
        await logout();
      } else {
        showToast('error', 'No se borró', r.message);
      }
    } catch (err: any) {
      showToast('error', 'No se borró', mensajeDelServidor(err, 'No se pudo borrar la cuenta. Nada cambió.'));
    } finally {
      setEnCurso(false);
    }
  };

  const cerrarBorrado = () => {
    setBorrando(false);
    setClaveBorrar('');
    setPalabra('');
  };

  return (
    <ScrollView style={{ backgroundColor: colors.background }} contentContainerStyle={styles.contenido} keyboardShouldPersistTaps="handled">
      <Card style={styles.seccion}>
        <AppText variant="label" style={styles.titulo}>Tus datos</AppText>
        <Input label="Nombre" value={nombre} onChangeText={setNombre} autoComplete="name" error={errores.nombre} />
        <Input label="Correo electrónico" value={correo} onChangeText={setCorreo} keyboardType="email-address"
          autoComplete="email" autoCapitalize="none" error={errores.correo} />
        <Button title="Guardar mis datos" onPress={guardar} loading={guardando} />
      </Card>

      <Card style={styles.seccion}>
        <AppText variant="label" style={styles.titulo}>Correo</AppText>
        {verificado === true && <AppText variant="body" color={colors.success}>Tu correo está confirmado.</AppText>}
        {verificado === false && (
          <>
            <AppText variant="body" color={colors.textSecondary} style={styles.texto}>
              Tu correo no está confirmado. Confirmarlo te deja recuperar la cuenta si olvidas la contraseña.
            </AppText>
            {capacidades.correoDisponible && (
              <Button title="Enviarme el enlace" variant="outline" onPress={reenviar} loading={enviando} style={styles.boton} />
            )}
            <Button title="Tengo un código" variant="outline" onPress={() => navigation.navigate('VerificarCorreo')} style={styles.boton} />
          </>
        )}
      </Card>

      <Card style={styles.seccion}>
        <AppText variant="label" style={styles.titulo}>Privacidad</AppText>
        <AppText variant="body" color={colors.textSecondary} style={styles.texto}>
          Puedes consultar, corregir y llevarte tus datos cuando quieras.
        </AppText>
        <Button title="Descargar mis datos (Excel)" variant="outline" onPress={() => navigation.navigate('ExportImport')} style={styles.boton} />
        <Button title="Política de privacidad" variant="outline" onPress={() => navigation.navigate('Legal', { doc: 'privacidad' })} style={styles.boton} />
        <Button title="Términos y condiciones" variant="outline" onPress={() => navigation.navigate('Legal', { doc: 'terminos' })} style={styles.boton} />
      </Card>

      {capacidades.borrarCuentaHabilitado && (
        <Card style={[styles.seccion, { borderColor: colors.danger, borderWidth: 1 }]}>
          <AppText variant="label" style={styles.titulo}>Borrar mi cuenta</AppText>
          <AppText variant="body" color={colors.textSecondary} style={styles.texto}>
            Se borran tu cuenta y tus datos personales. No se puede deshacer.
          </AppText>
          <Button title="Quiero borrar mi cuenta" variant="danger" onPress={() => setBorrando(true)} />
        </Card>
      )}

      <Modal visible={borrando} transparent animationType="fade" onRequestClose={cerrarBorrado}>
        <View style={styles.fondo}>
          <ScrollView contentContainerStyle={[styles.hoja, { backgroundColor: colors.surface }]} accessibilityViewIsModal keyboardShouldPersistTaps="handled">
            <AppText variant="subtitle">¿Borrar tu cuenta para siempre?</AppText>
            <AppText variant="body" color={colors.textSecondary}>
              Se borran tus movimientos, categorías, programados, tarjetas y presupuestos personales. Si compartes un hogar, lo del hogar (categorías comunes y lo que ya se pagó en ellas) queda para la otra persona: no se le borra nada. Si estás sola en el hogar, el hogar se cierra.
            </AppText>
            <AppText variant="body" color={colors.textSecondary}>
              Antes puedes descargar tus datos en Excel desde esta misma pantalla.
            </AppText>
            <Input label="Tu contraseña" value={claveBorrar} onChangeText={setClaveBorrar} secureTextEntry
              autoComplete="current-password" autoCapitalize="none" />
            <Input label={`Escribe ${PALABRA_PARA_BORRAR} para confirmar`} value={palabra} onChangeText={setPalabra}
              autoCapitalize="characters" placeholder={PALABRA_PARA_BORRAR} />
            <Button title="Sí, borrar mi cuenta" variant="danger" onPress={borrarCuenta} loading={enCurso} disabled={!puedeBorrar} />
            <Button title="Cancelar" variant="outline" onPress={cerrarBorrado} />
          </ScrollView>
        </View>
      </Modal>
    </ScrollView>
  );
};

const styles = StyleSheet.create({
  contenido: { padding: spacing.xl, paddingBottom: 48 },
  seccion: { marginBottom: spacing.md },
  titulo: { marginBottom: spacing.sm },
  texto: { marginBottom: spacing.sm },
  boton: { marginTop: spacing.xs },
  fondo: { flex: 1, backgroundColor: 'rgba(0,0,0,0.6)', justifyContent: 'center', padding: spacing.lg },
  hoja: { borderRadius: 16, padding: spacing.lg, gap: spacing.sm },
});

export default MiCuentaScreen;
