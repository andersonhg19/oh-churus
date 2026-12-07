/*
 * CONFIGURACION DE LA APP MOVIL (Expo / EAS).
 *
 * Parte de app.json (que sigue siendo lo que usa la web) y le anade lo que
 * piden las tiendas. Lo que el dueno puede querer cambiar va por variables de
 * entorno, sin tocar este archivo:
 *
 *   OC_APP_ID      identificador de la app en las tiendas (Android "package" e
 *                  iOS "bundleIdentifier"). Por defecto com.ohchurus.app.
 *                  OJO: una vez publicado ya no se puede cambiar.
 *   OC_APP_NAME    nombre que se ve bajo el icono. Por defecto el de app.json.
 *   EAS_PROJECT_ID lo da "eas init"; sin el, EAS lo pide al compilar.
 *
 * Ver documentación/publicacion/README.md.
 */
const ID_POR_DEFECTO = 'com.ohchurus.app';

module.exports = ({ config }) => {
  const appId = process.env.OC_APP_ID || ID_POR_DEFECTO;
  const proyecto = process.env.EAS_PROJECT_ID;
  return {
    ...config,
    name: process.env.OC_APP_NAME || config.name,
    scheme: 'ohchurus',
    ios: {
      ...config.ios,
      bundleIdentifier: appId,
      /* No hay diseno para iPad: con true, Apple exige capturas de iPad y
         revisa la app en iPad. */
      supportsTablet: false,
      infoPlist: {
        ...(config.ios && config.ios.infoPlist),
        /* Solo HTTPS estandar: no hay cifrado propio que declarar. */
        ITSAppUsesNonExemptEncryption: false,
      },
    },
    android: {
      ...config.android,
      package: appId,
      /* La app no usa camara, microfono, ubicacion, contactos ni archivos:
         se bloquean por si alguna libreria los pide de rebote. Menos
         permisos = formulario de seguridad de datos mas corto. */
      blockedPermissions: [
        'android.permission.CAMERA',
        'android.permission.RECORD_AUDIO',
        'android.permission.ACCESS_FINE_LOCATION',
        'android.permission.ACCESS_COARSE_LOCATION',
        'android.permission.READ_CONTACTS',
        'android.permission.READ_EXTERNAL_STORAGE',
        'android.permission.WRITE_EXTERNAL_STORAGE',
        'android.permission.SYSTEM_ALERT_WINDOW',
      ],
    },
    extra: {
      ...config.extra,
      ...(proyecto ? { eas: { projectId: proyecto } } : {}),
    },
  };
};
