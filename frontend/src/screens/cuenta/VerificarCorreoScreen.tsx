import React, { useEffect, useRef, useState } from 'react';
import { ScrollView, StyleSheet } from 'react-native';
import { useTheme } from '../../contexts/ThemeContext';
import { useAuth } from '../../contexts/AuthContext';
import AppText from '../../components/atoms/Text';
import Input from '../../components/atoms/Input';
import Button from '../../components/atoms/Button';
import Spinner from '../../components/atoms/Spinner';
import { spacing } from '../../theme';
import { authService } from '../../services/authService';
import { mensajeDelServidor } from '../../utils/mensajes';
import { volverOInicio } from '../../navigation/linking';

/*
 * CONFIRMAR EL CORREO con el codigo del enlace.
 *
 * Funciona con o sin sesion (el enlace se puede abrir en otro navegador). Si
 * llega con ?token= se confirma solo al abrir; si no, se pega el codigo.
 */
const VerificarCorreoScreen: React.FC<any> = ({ navigation, route }) => {
  const { colors } = useTheme();
  const { isAuthenticated } = useAuth();
  const inicial = route?.params?.token ? String(route.params.token) : '';
  const [token, setToken] = useState(inicial);
  const [estado, setEstado] = useState<'pidiendo' | 'enviando' | 'listo' | 'fallo'>(inicial ? 'enviando' : 'pidiendo');
  const [mensaje, setMensaje] = useState('');
  const yaIntento = useRef(false);

  const confirmar = async (codigo: string) => {
    if (!codigo.trim()) {
      setEstado('fallo');
      setMensaje('Pega el código que te llegó al correo.');
      return;
    }
    setEstado('enviando');
    try {
      const r = await authService.verificarCorreo(codigo.trim());
      setEstado(r.correct ? 'listo' : 'fallo');
      setMensaje(r.correct ? 'Tu correo quedó confirmado.' : r.message);
    } catch (err: any) {
      setEstado('fallo');
      setMensaje(mensajeDelServidor(err, 'El enlace no es válido o ya venció.'));
    }
  };

  useEffect(() => {
    if (inicial && !yaIntento.current) {
      yaIntento.current = true;
      confirmar(inicial);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const seguir = () => (isAuthenticated ? volverOInicio(navigation) : navigation.navigate('Login'));

  return (
    <ScrollView style={{ backgroundColor: colors.background }} contentContainerStyle={styles.contenido} keyboardShouldPersistTaps="handled">
      <AppText variant="title" style={styles.titulo}>Confirmar el correo</AppText>
      {estado === 'enviando' && <Spinner />}
      {estado === 'listo' && (
        <AppText variant="body" color={colors.success} style={styles.texto} accessibilityLabel={mensaje}>{mensaje}</AppText>
      )}
      {(estado === 'pidiendo' || estado === 'fallo') && (
        <>
          {estado === 'fallo' && (
            <AppText variant="body" color={colors.danger} style={styles.texto}>{mensaje}</AppText>
          )}
          <Input
            label="Código del correo"
            value={token}
            onChangeText={setToken}
            placeholder="Pega aquí el código"
            autoCapitalize="none"
            returnKeyType="go"
            onSubmitEditing={() => confirmar(token)}
          />
          <Button title="Confirmar" onPress={() => confirmar(token)} size="large" style={styles.boton} />
        </>
      )}
      <Button title={isAuthenticated ? 'Volver' : 'Ir a entrar'} variant="outline" onPress={seguir} style={styles.boton} />
    </ScrollView>
  );
};

const styles = StyleSheet.create({
  contenido: { flexGrow: 1, justifyContent: 'center', padding: spacing.xl },
  titulo: { marginBottom: spacing.lg },
  texto: { marginBottom: spacing.md },
  boton: { marginTop: spacing.sm },
});

export default VerificarCorreoScreen;
