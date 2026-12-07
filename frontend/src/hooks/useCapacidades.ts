import { useEffect, useState } from 'react';
import { authService } from '../services/authService';
import { Capacidades } from '../types';

/*
 * QUE DEJA HACER ESTA INSTALACION.
 *
 * La misma app sirve a la instalacion de la familia (registro cerrado, sin
 * correo saliente) y a una instancia publica para las tiendas (registro
 * abierto, SMTP, borrar la cuenta). El servidor lo dice en
 * /v1/auth/capacidades y la app solo ofrece lo que funciona.
 *
 * Mientras no contesta, o si falla, se asume lo mas cerrado: es mejor no
 * mostrar un boton que mostrar uno que termina en error.
 */
export const CAPACIDADES_CERRADAS: Capacidades = {
  registroAbierto: false,
  correoDisponible: false,
  borrarCuentaHabilitado: false,
  versionPrivacidad: '',
};

export const useCapacidades = (): Capacidades => {
  const [capacidades, setCapacidades] = useState<Capacidades>(CAPACIDADES_CERRADAS);
  useEffect(() => {
    let vivo = true;
    Promise.resolve()
      .then(() => authService.capacidades())
      .then((r) => {
        if (vivo && r?.correct && r.object) setCapacidades({ ...CAPACIDADES_CERRADAS, ...r.object });
      })
      .catch(() => { /* se queda lo cerrado */ });
    return () => { vivo = false; };
  }, []);
  return capacidades;
};
