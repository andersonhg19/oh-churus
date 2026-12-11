import React, { useEffect, useMemo, useRef, useState } from 'react';
import { View, StyleSheet, ScrollView, TouchableOpacity, TextInput, Modal } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import AsyncStorage from '@react-native-async-storage/async-storage';
import AppText from '../../components/atoms/Text';
import Icono from '../../components/atoms/Icono';
import { tintaSobre } from '../../utils/tinta';
import { textoLegibleSobre } from '../../theme/contraste';
import Teclado, { useTecladoFisico } from '../../components/molecules/Teclado';
import Calendario, { moverDias } from '../../components/molecules/Calendario';
import ConfirmarDescarte from '../../components/molecules/ConfirmarDescarte';
import { nombreTarjeta } from '../../utils/medioDePago';
import { PALETA } from '../../components/molecules/DonaDeCategorias';
import { useTheme } from '../../contexts/ThemeContext';
import { useToast } from '../../contexts/ToastContext';
import { useAuth } from '../../contexts/AuthContext';
import { useAhorros, useMisTarjetas } from '../../hooks/useAhorros';
import { useAccionUnica } from '../../hooks/useAccionUnica';
import { categoryService } from '../../services/categoryService';
import { movementService } from '../../services/movementService';
import { evaluar, mostrar, pulsar, tieneOperacion } from '../../utils/calculadora';
import { fechaLocalISO, formatCurrency, formatDateShort } from '../../utils/format';
import { Category, CategoryType, Movement } from '../../types';
import { TOPE_DE_LISTA } from '../../utils/listas';
import { confirmarBorrado } from '../../utils/confirmar';
import { mensajeDelServidor } from '../../utils/mensajes';

interface Props {
  navigation: any;
  route: {
    params?: {
      tipo?: CategoryType;
      categoriaId?: string | number;
      /** Con que se paga de entrada: 'ahorro:<id>' o 'tarjeta:<id>'. */
      pagadoCon?: string;
      /** Editar este movimiento: la misma pantalla, con todo precargado. */
      movement?: Movement;
      /** Anotar un sub-gasto de este pago (desde "Por confirmar"). */
      parentMovement?: Movement;
    };
  };
}

/** Verde del ahorro: distinto del verde de los ingresos, siempre con la alcancia. */
export const VERDE_AHORRO = '#1FA67A';
const CUOTAS_RAPIDAS = [1, 3, 6, 12, 24, 36];

const sinTildes = (t: string) => t.normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase();

const claveRecientes = (tipo: CategoryType) => `oc.recientes.${tipo}`;

async function leerRecientes(tipo: CategoryType): Promise<string[]> {
  try {
    const v = await AsyncStorage.getItem(claveRecientes(tipo));
    const l = v ? JSON.parse(v) : [];
    return Array.isArray(l) ? l.map(String) : [];
  } catch {
    return [];
  }
}

async function recordarReciente(tipo: CategoryType, id: string) {
  try {
    const antes = await leerRecientes(tipo);
    const nuevos = [id, ...antes.filter((x) => x !== id)].slice(0, 6);
    await AsyncStorage.setItem(claveRecientes(tipo), JSON.stringify(nuevos));
  } catch {
    /* sin recientes no pasa nada */
  }
}

/*
 * ANOTAR. La categoria puede venir elegida (desde la dona): entonces son el
 * monto y un toque. Si no, se elige de una LISTA (con buscador y las
 * recientes a mano), no de una fila de botones con todas.
 *
 * "Pagado con" dice de donde salio la plata: de los fondos del mes (lo de
 * siempre), de un ahorro (no baja lo libre del mes, baja el ahorro) o de una
 * tarjeta (y a cuantas cuotas: cada cuota cuenta en su mes). Meter plata a un
 * ahorro es anotar en esa categoria, en verde.
 *
 * EDITAR es esta misma pantalla con el movimiento precargado (`movement`): antes
 * editar abria otro formulario, el "clasico", con otro diseno. Tambien anota un
 * sub-gasto (`parentMovement`): va en la categoria de su padre y sin "Pagado con".
 */
const AnotarScreen: React.FC<Props> = ({ navigation, route }) => {
  const { colors } = useTheme();
  const { showToast } = useToast();
  const { user } = useAuth();
  const insets = useSafeAreaInsets();
  const existente = route.params?.movement;
  const padre = route.params?.parentMovement;
  const esEdicion = !!existente;
  /* La categoria con la que se abre: la del movimiento, la del padre o la pedida. */
  const categoriaInicialId = existente?.categoryId ?? padre?.categoryId ?? route.params?.categoriaId;
  const [tipo, setTipo] = useState<CategoryType>(
    existente?.categoryType || padre?.categoryType || route.params?.tipo || 'EXPENSE');

  /* De donde salio la plata del movimiento que se edita. */
  const fuenteInicial = existente
    ? (existente.fundedFromCategoryId ? `ahorro:${existente.fundedFromCategoryId}`
      : existente.cardId ? `tarjeta:${existente.cardId}` : null)
    : route.params?.pagadoCon || null;

  const [todas, setTodas] = useState<Category[]>([]);
  /* Si las categorias no llegan, se dice y se puede reintentar: antes la hoja
     quedaba vacia sin explicacion y no habia como anotar. */
  const [sinCategorias, setSinCategorias] = useState(false);
  const [intentoCategorias, setIntentoCategorias] = useState(0);
  const [categoria, setCategoria] = useState<Category | null>(null);
  const [expresion, setExpresion] = useState(
    existente && Number(existente.amount) > 0 ? String(Math.round(Number(existente.amount))) : '');
  const [fecha, setFecha] = useState(existente?.date ? existente.date.slice(0, 10) : fechaLocalISO());
  const [pagado, setPagado] = useState(existente?.confirmed ?? true);
  const [nota, setNota] = useState(existente?.description || '');
  const [eligiendoFecha, setEligiendoFecha] = useState(false);
  const [eligiendoCategoria, setEligiendoCategoria] = useState(false);
  const [eligiendoFuente, setEligiendoFuente] = useState(false);
  const [busqueda, setBusqueda] = useState('');
  const [recientes, setRecientes] = useState<string[]>([]);
  /* De donde sale la plata: null = fondos del mes; 'ahorro:<id>' o 'tarjeta:<id>'. */
  const [fuente, setFuente] = useState<string | null>(fuenteInicial);
  const [cuotas, setCuotas] = useState(1);
  const [descartando, setDescartando] = useState(false);
  const [tipoTocado, setTipoTocado] = useState(false);
  /* Lo que habia al abrir: cerrar pregunta solo si algo cambio. */
  const inicial = useRef({
    expresion, nota, fecha, pagado, fuente: fuenteInicial,
    categoriaId: String(categoriaInicialId ?? ''),
  }).current;
  /* Salir sin preguntar: al anotar, guardar o borrar. */
  const salirSinPreguntar = useRef(false);
  /* Lo que se iba a hacer cuando se pidio salir (atras del navegador, gesto). */
  const salidaPendiente = useRef<any>(null);
  const ahorros = useAhorros();
  const tarjetas = useMisTarjetas();

  useEffect(() => {
    if (!user) return;
    (async () => {
      try {
        const r = await categoryService.getAll({ userId: user.userId, page: 0, size: TOPE_DE_LISTA });
        if (!r.correct) throw new Error(r.message);
        setSinCategorias(false);
        const lista: Category[] = r.object?.list || [];
        setTodas(lista);
        const mov = existente || padre;
        if (mov) {
          /* Al editar (o en un sub-gasto) la categoria es la del movimiento,
             aunque ya este inactiva, y el tipo sale de ella. Si no esta en la
             lista, se arma con lo que trae el movimiento para no perderla. */
          const encontrada = lista.find((c) => String(c.id) === String(mov.categoryId));
          const cat = encontrada || ({
            id: mov.categoryId, userId: mov.userId, name: mov.categoryName || '',
            type: mov.categoryType || 'EXPENSE', icon: mov.categoryIcon, color: mov.categoryColor,
          } as Category);
          setCategoria(cat);
          setTipo(cat.type);
        } else {
          /* Sin categoria pedida no se elige ninguna: con la primera por orden
             alfabetico ("Ahorro") un gasto podia quedar anotado como ahorro. */
          setCategoria(lista.find((c) => c.type === tipo && c.active !== false
            && String(c.id) === String(route.params?.categoriaId)) || null);
        }
      } catch (err) {
        console.warn('Anotar: no se pudieron traer las categorias', err);
        setTodas([]);
        setSinCategorias(true);
      }
    })();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [user, route.params?.categoriaId, intentoCategorias]);

  useEffect(() => { leerRecientes(tipo).then(setRecientes); }, [tipo]);

  const categorias = useMemo(() => todas.filter((c) => c.type === tipo && c.active !== false)
    .sort((a, b) => a.name.localeCompare(b.name)), [todas, tipo]);

  const monto = evaluar(expresion);
  const idsAhorro = useMemo(() => new Set(ahorros.map((a) => a.id)), [ahorros]);
  const esDeposito = tipo === 'EXPENSE' && !!categoria && idsAhorro.has(String(categoria.id));
  const color = tipo === 'INCOME' ? colors.income : esDeposito ? VERDE_AHORRO : colors.expense;
  const colorDe = useMemo(() => {
    const mapa: Record<string, string> = {};
    categorias.forEach((c, i) => { mapa[c.id] = c.color || PALETA[i % PALETA.length]; });
    return mapa;
  }, [categorias]);

  const [claseFuente, idFuente] = (fuente || '').split(':');
  const ahorroElegido = claseFuente === 'ahorro' ? ahorros.find((a) => a.id === idFuente) : undefined;
  const tarjetaElegida = claseFuente === 'tarjeta' ? tarjetas.find((t) => String(t.id) === idFuente) : undefined;
  /* Un deposito, un ingreso o un sub-gasto siempre salen de lo del mes; y el
     ahorro no se paga con el mismo ahorro. */
  const puedeElegirFuente = tipo === 'EXPENSE' && !esDeposito && !padre;
  /* Al editar, el medio que ya tenia vale aunque no este en mis listas (la
     tarjeta de la pareja) o aunque las listas no hayan llegado: si no, guardar
     lo quitaria sin que nadie lo pidiera. */
  const conAhorro = puedeElegirFuente && claseFuente === 'ahorro' && !!idFuente
    && idFuente !== String(categoria?.id) && (!!ahorroElegido || esEdicion);
  const conTarjeta = puedeElegirFuente && claseFuente === 'tarjeta' && !!idFuente && (!!tarjetaElegida || esEdicion);
  const fuenteValida = conAhorro || conTarjeta;

  const guardarMovimiento = async () => {
    if (!categoria || monto <= 0 || !user) return;
    try {
      const datos: Partial<Movement> & Record<string, any> = {
        ...(existente && { id: existente.id }),
        userId: user.userId,
        categoryId: categoria.id,
        amount: monto,
        date: fecha,
        description: nota.trim() || undefined,
        confirmed: padre || conTarjeta ? true : pagado,
        ...(padre && { parentMovementId: padre.id }),
        /* Al editar, 0 quiere decir "ya no": asi se quita el ahorro o la tarjeta.
           Tambien al pasar un gasto a ingreso: si no se mandaba, el servidor
           conservaba el medio anterior y respondia "Solo un gasto se paga con
           el ahorro", sin forma de arreglarlo desde la pantalla de ingreso.
           Las cuotas no se cambian al editar (se borra y se anota de nuevo). */
        ...(!padre && (conAhorro || esEdicion) && {
          fundedFromCategoryId: conAhorro ? Number(idFuente) : 0,
        }),
        ...(!padre && (conTarjeta || esEdicion) && {
          cardId: conTarjeta ? Number(idFuente) : 0,
        }),
        ...(!esEdicion && conTarjeta && { installments: cuotas }),
      };
      const r = await movementService.save(datos);
      if (!r.correct) {
        showToast('error', esEdicion ? 'No se pudo guardar' : 'No se pudo anotar', r.message);
        return;
      }
      if (!esEdicion) recordarReciente(tipo, String(categoria.id));
      const titulo = esEdicion ? 'Actualizado' : padre ? 'Sub-gasto registrado'
        : tipo === 'INCOME' ? 'Ingreso anotado' : esDeposito ? 'Depositado en el ahorro' : 'Gasto anotado';
      const detalle = !esEdicion && conTarjeta && cuotas > 1
        ? `${categoria.name} · ${cuotas} cuotas de ${formatCurrency(Math.floor(monto / cuotas))}`
        : `${categoria.name} · ${formatCurrency(monto)}`;
      showToast('success', titulo, detalle);
      salirSinPreguntar.current = true;
      navigation.goBack();
    } catch (e: any) {
      showToast('error', 'Error', mensajeDelServidor(e, esEdicion ? 'No se pudo guardar' : 'No se pudo anotar'));
    }
  };
  /* Cerrojo sincrono contra el doble toque (y el Enter repetido): un solo movimiento. */
  const { ejecutando: guardando, ejecutar: guardar } = useAccionUnica(guardarMovimiento);

  const borrarMovimiento = async () => {
    if (!existente) return;
    try {
      const r = await movementService.delete(String(existente.id));
      if (r.correct) {
        showToast('success', 'Eliminado');
        salirSinPreguntar.current = true;
        navigation.goBack();
      } else {
        showToast('error', 'Error', r.message);
      }
    } catch (e: any) {
      showToast('error', 'Error', mensajeDelServidor(e, 'No se pudo eliminar'));
    }
  };
  const { ejecutando: borrando, ejecutar: borrar } = useAccionUnica(borrarMovimiento);
  /* Borrar pide confirmacion: no se borra al primer toque. */
  const pedirBorrar = () => confirmarBorrado(existente?.description || 'este movimiento', () => { borrar(); });

  /* Gasto <-> ingreso (lo que antes solo se podia en el formulario clasico). */
  const cambiarTipo = () => {
    const otro: CategoryType = tipo === 'INCOME' ? 'EXPENSE' : 'INCOME';
    setTipo(otro);
    setTipoTocado(true);
    if (categoria && categoria.type !== otro) setCategoria(null);
  };

  /* El texto sobre el ambar se calcula: casi negro en el tema oscuro, blanco en el claro. */
  const tintaPrimaria = textoLegibleSobre(colors.primary);
  /* Y el de la cabecera, sobre el rojo o el verde: el blanco sobre #FF6B6B era 2,78:1. */
  const tinta = textoLegibleSobre(color);
  const fondoPildora = tinta === '#FFFFFF' ? 'rgba(0,0,0,0.22)' : 'rgba(255,255,255,0.35)';

  const circulo = (c: Category, tam = 32) => {
    const fondo = idsAhorro.has(String(c.id)) && tipo === 'EXPENSE' ? VERDE_AHORRO : colorDe[c.id] || c.color || PALETA[0];
    return (
      <View style={[styles.punto, { width: tam, height: tam, borderRadius: tam / 2, backgroundColor: fondo }]}>
        <Icono nombre={c.icon} color={tintaSobre(fondo)} tamano={Math.round(tam * 0.55)} />
      </View>
    );
  };

  const elegir = (c: Category) => {
    setCategoria(c);
    setEligiendoCategoria(false);
    setBusqueda('');
  };

  const hoy = fechaLocalISO();
  const tituloCabecera = esEdicion
    ? `Editar ${tipo === 'INCOME' ? 'ingreso' : esDeposito ? `depósito en ${categoria?.name}` : 'gasto'}`
    : tipo === 'INCOME' ? 'Ingreso' : esDeposito ? `Depositar en ${categoria?.name}` : 'Gasto';
  const verbo = esEdicion ? 'Guardar' : padre ? 'Registrar sub-gasto' : esDeposito ? 'Depositar' : 'Anotar';
  const textoFecha = fecha === hoy ? 'Hoy' : fecha === moverDias(hoy, -1) ? 'Ayer' : formatDateShort(fecha);

  const filtradas = categorias.filter((c) => !busqueda.trim() || sinTildes(c.name).includes(sinTildes(busqueda.trim())));
  const gastos = filtradas.filter((c) => !(tipo === 'EXPENSE' && idsAhorro.has(String(c.id))));
  const deAhorro = filtradas.filter((c) => tipo === 'EXPENSE' && idsAhorro.has(String(c.id)));
  const recientesCat = recientes.map((id) => categorias.find((c) => String(c.id) === id)).filter(Boolean) as Category[];
  const vinoElegida = inicial.categoriaId !== '';

  const textoFuente = conAhorro ? (ahorroElegido ? `Del ${ahorroElegido.nombre}` : 'Con el ahorro')
    : conTarjeta ? (tarjetaElegida ? nombreTarjeta(tarjetaElegida.name) : 'Con tarjeta') : 'Fondos del mes';
  /* Al editar, lo que este movimiento ya habia sacado del ahorro vuelve a contar. */
  const yaSalia = existente && existente.confirmed && conAhorro
    && String(existente.fundedFromCategoryId) === idFuente ? Number(existente.amount) : 0;
  const saldoTras = ahorroElegido ? ahorroElegido.saldo + yaSalia - monto : 0;
  const cuotaMes = cuotas > 0 ? Math.floor(monto / cuotas) : monto;
  const cuotasDeLaCompra = existente?.installmentTotal || 1;

  /* Hay algo escrito que se perderia al cerrar. Lo que llego ya elegido
     (desde la dona, desde Ahorros, o el movimiento que se edita) no cuenta. */
  const hayAlgoEscrito = expresion !== inicial.expresion || nota.trim() !== inicial.nota.trim() || fecha !== inicial.fecha
    || (esEdicion && pagado !== inicial.pagado) || tipoTocado
    || (!!categoria && String(categoria.id) !== inicial.categoriaId)
    || (fuente || null) !== (inicial.fuente || null);
  const hayAlgoRef = useRef(hayAlgoEscrito);
  hayAlgoRef.current = hayAlgoEscrito;

  const salir = () => {
    salirSinPreguntar.current = true;
    setDescartando(false);
    const accion = salidaPendiente.current;
    salidaPendiente.current = null;
    if (accion && navigation.dispatch) navigation.dispatch(accion);
    else navigation.goBack();
  };
  const cerrar = () => {
    if (hayAlgoEscrito && !guardando) setDescartando(true);
    else salir();
  };

  /* El atras del navegador o del celular tambien pregunta. */
  useEffect(() => {
    if (!navigation.addListener) return undefined;
    return navigation.addListener('beforeRemove', (e: any) => {
      if (salirSinPreguntar.current || !hayAlgoRef.current) return;
      e.preventDefault();
      salidaPendiente.current = e.data?.action || null;
      setDescartando(true);
    });
  }, [navigation]);

  const hojaAbierta = eligiendoCategoria || eligiendoFuente || eligiendoFecha || descartando;
  const puedeGuardar = !!categoria && monto > 0 && !guardando && !borrando;
  useTecladoFisico({
    activo: true,
    onTecla: (t) => { if (!hojaAbierta) setExpresion((e) => pulsar(e, t)); },
    onListo: () => { if (!hojaAbierta && puedeGuardar) guardar(); },
    onCerrar: () => {
      if (descartando) setDescartando(false);
      else if (eligiendoCategoria) setEligiendoCategoria(false);
      else if (eligiendoFuente) setEligiendoFuente(false);
      else if (eligiendoFecha) setEligiendoFecha(false);
      else cerrar();
    },
  });

  const fila = (c: Category) => {
    const saldo = ahorros.find((a) => a.id === String(c.id))?.saldo;
    return (
      <TouchableOpacity key={c.id} style={[styles.fila, { borderBottomColor: colors.border }]} onPress={() => elegir(c)}
        accessibilityRole="button" accessibilityLabel={`Categoría ${c.name}${saldo !== undefined ? `, hay ${formatCurrency(saldo)}` : ''}`}>
        {circulo(c)}
        <AppText variant="body" style={{ flex: 1, fontWeight: categoria?.id === c.id ? '800' : '500' }}>{c.name}</AppText>
        {saldo !== undefined && (
          <AppText variant="caption" style={{ color: VERDE_AHORRO, fontWeight: '700' }}>{`hay ${formatCurrency(saldo)}`}</AppText>
        )}
        {categoria?.id === c.id && <Icono nombre="check" color={colors.primary} />}
      </TouchableOpacity>
    );
  };

  const opcionFuente = (clave: string | null, titulo: string, detalle: string, icono: string, tono: string) => {
    const activa = (fuente || null) === clave || (clave === null && !fuenteValida);
    return (
      <TouchableOpacity key={clave || 'mes'} style={[styles.fila, { borderBottomColor: colors.border }]}
        onPress={() => { setFuente(clave); if (!clave || !clave.startsWith('tarjeta')) setCuotas(1); setEligiendoFuente(false); }}
        accessibilityRole="radio" accessibilityState={{ selected: activa }} accessibilityLabel={`${titulo}. ${detalle}`}>
        <View style={[styles.punto, { width: 32, height: 32, borderRadius: 16, backgroundColor: tono }]}>
          <Icono nombre={icono} color={tintaSobre(tono)} tamano={18} />
        </View>
        <View style={{ flex: 1 }}>
          <AppText variant="body" style={{ fontWeight: activa ? '800' : '600' }}>{titulo}</AppText>
          <AppText variant="caption" color={colors.textSecondary}>{detalle}</AppText>
        </View>
        {activa && <Icono nombre="check" color={colors.primary} />}
      </TouchableOpacity>
    );
  };

  return (
    <View style={[styles.pantalla, { backgroundColor: colors.background, paddingBottom: insets.bottom }]}>
      <View style={[styles.monto, { backgroundColor: color, paddingTop: insets.top + 8 }]}>
        <View style={styles.filaMonto}>
          <TouchableOpacity onPress={cerrar} style={styles.cerrar} accessibilityRole="button"
            accessibilityLabel={esEdicion ? 'Cerrar sin guardar' : 'Cerrar sin anotar'}>
            <Icono nombre="close" color={tinta} />
          </TouchableOpacity>
          {padre ? (
            <AppText variant="caption" style={{ color: tinta, fontWeight: '700', flex: 1 }}>Sub-gasto</AppText>
          ) : (
            /* Tocar el titulo cambia entre gasto e ingreso (antes solo se podia
               en el formulario clasico). */
            <TouchableOpacity onPress={cambiarTipo} style={styles.titulo} accessibilityRole="button"
              accessibilityLabel={`${tituloCabecera}. Cambiar a ${tipo === 'INCOME' ? 'gasto' : 'ingreso'}`}>
              <AppText variant="caption" style={{ color: tinta, fontWeight: '700' }}>{tituloCabecera}</AppText>
              <AppText variant="caption" style={{ color: tinta, fontWeight: '700' }}>▾</AppText>
            </TouchableOpacity>
          )}
          <TouchableOpacity onPress={() => setEligiendoFecha(true)} style={[styles.fechaCabecera, { backgroundColor: fondoPildora }]}
            accessibilityRole="button" accessibilityLabel={`Fecha ${textoFecha}. Cambiar la fecha`}>
            <Icono nombre="calendar" color={tinta} tamano={16} />
            <AppText variant="caption" style={{ color: tinta, fontWeight: '800' }}>{textoFecha} ▾</AppText>
          </TouchableOpacity>
        </View>
        <AppText variant="title" style={{ color: tinta, textAlign: 'right' }} accessibilityLabel={`Monto ${formatCurrency(monto)}`}>
          {mostrar(expresion)}
        </AppText>
        {tieneOperacion(expresion) && (
          <AppText variant="body" style={{ color: tinta, textAlign: 'right' }}>= {formatCurrency(monto)}</AppText>
        )}
      </View>

      <ScrollView style={{ flexGrow: 0, flexShrink: 1 }} contentContainerStyle={styles.campos} keyboardShouldPersistTaps="handled">
        {/* Sub-gasto: las dos lineas son una sola idea, de que pago cuelga y
            cuanto tenia; va en la categoria del padre, asi que no se elige. */}
        {padre && (
          <View style={[styles.campo, styles.padre, { backgroundColor: colors.surfaceLight, borderColor: colors.primary }]}
            accessible
            accessibilityLabel={`Sub-gasto de ${padre.description || padre.categoryName}. Presupuesto ${formatCurrency(padre.amount)}, categoría ${padre.categoryName}`}>
            <AppText variant="body" style={{ fontWeight: '700' }}>{`Sub-gasto de: ${padre.description || padre.categoryName}`}</AppText>
            <AppText variant="caption" color={colors.textSecondary}>
              {`Presupuesto: ${formatCurrency(padre.amount)} · Categoría: ${padre.categoryName}`}
            </AppText>
          </View>
        )}
        {!padre && <AppText variant="caption" color={colors.textSecondary}>Categoría</AppText>}
        {sinCategorias && (
          <TouchableOpacity style={[styles.campo, { backgroundColor: colors.surfaceLight, borderColor: colors.danger }]}
            onPress={() => setIntentoCategorias((n) => n + 1)} accessibilityRole="button"
            accessibilityLabel="No se pudieron traer las categorías. Reintentar">
            <AppText variant="body" style={{ flex: 1 }} color={colors.danger}>No se pudieron traer las categorías</AppText>
            <AppText variant="body" style={{ fontWeight: '700' }} color={colors.primary}>Reintentar</AppText>
          </TouchableOpacity>
        )}
        {!padre && (
          <TouchableOpacity style={[styles.campo, { backgroundColor: colors.surfaceLight, borderColor: categoria ? colors.border : colors.primary }]}
            onPress={() => setEligiendoCategoria(true)} accessibilityRole="button"
            accessibilityLabel={categoria ? `Categoría ${categoria.name}. Cambiar la categoría` : 'Elegir la categoría'}>
            {categoria ? circulo(categoria, 28) : <Icono nombre="list" color={colors.textMuted} />}
            <AppText variant="body" style={{ flex: 1, fontWeight: '700', color: categoria ? colors.text : colors.textMuted }}>
              {categoria ? categoria.name : 'Elige la categoría'}
            </AppText>
            <AppText variant="body" color={colors.textMuted}>▾</AppText>
          </TouchableOpacity>
        )}
        {!vinoElegida && recientesCat.length > 0 && (
          <View style={styles.recientes}>
            {recientesCat.slice(0, 3).map((c) => (
              <TouchableOpacity key={c.id} style={[styles.chip, { backgroundColor: categoria?.id === c.id ? colors.primary : colors.surfaceLight }]}
                onPress={() => setCategoria(c)} accessibilityRole="button" accessibilityLabel={`Reciente ${c.name}`}>
                {circulo(c, 22)}
                <AppText variant="caption" style={{ fontWeight: '700', color: categoria?.id === c.id ? tintaPrimaria : colors.textSecondary }}>{c.name}</AppText>
              </TouchableOpacity>
            ))}
          </View>
        )}

        {puedeElegirFuente && (ahorros.length > 0 || tarjetas.length > 0 || fuenteValida) && (
          <>
            <AppText variant="caption" color={colors.textSecondary}>Pagado con</AppText>
            <TouchableOpacity style={[styles.campo, { backgroundColor: colors.surfaceLight,
              borderColor: conAhorro ? VERDE_AHORRO : colors.border }]}
              onPress={() => setEligiendoFuente(true)} accessibilityRole="button" accessibilityLabel={`Pagado con ${textoFuente}. Cambiar`}>
              <Icono nombre={conAhorro ? 'piggy-bank' : conTarjeta ? 'credit-card' : 'wallet'}
                color={conAhorro ? VERDE_AHORRO : colors.textSecondary} />
              <AppText variant="body" style={{ flex: 1, fontWeight: '700' }}>{textoFuente}</AppText>
              <AppText variant="body" color={colors.textMuted}>▾</AppText>
            </TouchableOpacity>
            {ahorroElegido && conAhorro && (
              <AppText variant="caption" style={{ color: saldoTras < 0 ? colors.warning : VERDE_AHORRO }}>
                {saldoTras < 0
                  ? `Ojo: en ${ahorroElegido.nombre} hay ${formatCurrency(ahorroElegido.saldo)}; quedaría en ${formatCurrency(saldoTras)}.`
                  : `No baja lo libre del mes. ${ahorroElegido.nombre} queda en ${formatCurrency(saldoTras)}.`}
              </AppText>
            )}
            {conTarjeta && esEdicion && (
              /* Las cuotas no se cambian al editar: la compra ya esta repartida. */
              <AppText variant="caption" color={colors.textSecondary}>
                {cuotasDeLaCompra > 1
                  ? `Cuota ${existente?.installmentNumber} de ${cuotasDeLaCompra}. Para cambiar las cuotas, borra la compra y anótala de nuevo.`
                  : 'A 1 cuota: cuenta completo este mes y queda en la tarjeta hasta que la pagues.'}
              </AppText>
            )}
            {conTarjeta && !esEdicion && (
              <View style={{ gap: 6 }}>
                <View style={styles.recientes}>
                  <AppText variant="caption" color={colors.textSecondary}>Cuotas</AppText>
                  {CUOTAS_RAPIDAS.map((n) => (
                    <TouchableOpacity key={n} style={[styles.cuota, { backgroundColor: cuotas === n ? colors.primary : colors.surfaceLight }]}
                      onPress={() => setCuotas(n)} accessibilityRole="radio" accessibilityState={{ selected: cuotas === n }}
                      accessibilityLabel={`${n} ${n === 1 ? 'cuota' : 'cuotas'}`}>
                      <AppText variant="caption" style={{ fontWeight: '800', color: cuotas === n ? tintaPrimaria : colors.textSecondary }}>{n}</AppText>
                    </TouchableOpacity>
                  ))}
                </View>
                <AppText variant="caption" color={colors.textSecondary}>
                  {cuotas === 1
                    ? 'A 1 cuota: cuenta completo este mes y queda en la tarjeta hasta que la pagues.'
                    : `${cuotas} cuotas de ${formatCurrency(cuotaMes)} al mes; la primera cuenta este mes.`}
                </AppText>
              </View>
            )}
          </>
        )}

        {/* La nota siempre a la vista: es lo que dice en que se gasto. */}
        <TextInput
          value={nota}
          onChangeText={setNota}
          placeholder="Nota: ¿en qué fue? (ej: almuerzo con Samy)"
          placeholderTextColor={colors.textMuted}
          style={[styles.nota, { backgroundColor: colors.surfaceLight, color: colors.text }]}
          accessibilityLabel="Nota del movimiento"
          maxLength={255}
        />

        <View style={styles.recientes}>
          {!conTarjeta && !padre && (
            <View style={[styles.segmento, { backgroundColor: colors.surfaceLight }]}>
              {[true, false].map((v) => (
                <TouchableOpacity key={String(v)} style={[styles.opcion, pagado === v && { backgroundColor: colors.primary }]}
                  onPress={() => setPagado(v)} accessibilityRole="radio" accessibilityState={{ selected: pagado === v }}
                  accessibilityLabel={v ? 'Ya pagado' : 'Por pagar'}>
                  <AppText variant="caption" style={{ fontWeight: '700', color: pagado === v ? tintaPrimaria : colors.textSecondary }}>
                    {v ? 'Ya pagado' : 'Por pagar'}
                  </AppText>
                </TouchableOpacity>
              ))}
            </View>
          )}
          {esEdicion && (
            <TouchableOpacity style={[styles.chip, { backgroundColor: colors.surfaceLight }]} onPress={pedirBorrar}
              disabled={guardando || borrando} accessibilityRole="button"
              accessibilityLabel={`Eliminar el movimiento ${existente?.description || existente?.categoryName || ''}`.trim()}>
              <Icono nombre="trash" color={colors.danger} tamano={16} />
              <AppText variant="caption" style={{ fontWeight: '700', color: colors.danger }}>
                {borrando ? 'Eliminando…' : 'Eliminar'}
              </AppText>
            </TouchableOpacity>
          )}
        </View>
      </ScrollView>

      <View style={{ flex: 1 }} />
      <Teclado
        expresion={expresion}
        onCambio={setExpresion}
        onListo={guardar}
        textoListo={guardando ? (esEdicion ? 'Guardando…' : 'Anotando…')
          : monto > 0 && !categoria ? `${verbo} · elige la categoría`
            : `${verbo}${monto > 0 ? ` ${formatCurrency(monto)}` : ''}`}
        listoDeshabilitado={!puedeGuardar}
      />

      <Modal visible={eligiendoCategoria} transparent animationType="slide" onRequestClose={() => setEligiendoCategoria(false)}>
        <View style={styles.fondo}>
          <TouchableOpacity style={{ flex: 1 }} onPress={() => setEligiendoCategoria(false)} accessibilityRole="button" accessibilityLabel="Cerrar la lista" />
          <View style={[styles.hojaAlta, { backgroundColor: colors.surface, paddingBottom: insets.bottom + 12 }]}>
            <AppText variant="subtitle">¿En qué?</AppText>
            <TextInput
              value={busqueda}
              onChangeText={setBusqueda}
              placeholder="Buscar categoría"
              placeholderTextColor={colors.textMuted}
              style={[styles.nota, { marginHorizontal: 0, backgroundColor: colors.surfaceLight, color: colors.text }]}
              accessibilityLabel="Buscar categoría"
            />
            <ScrollView keyboardShouldPersistTaps="handled">
              {!busqueda && recientesCat.length > 0 && (
                <>
                  <AppText variant="caption" color={colors.textSecondary} style={styles.seccion}>Recientes</AppText>
                  {recientesCat.slice(0, 5).map((c) => fila(c))}
                </>
              )}
              {gastos.length > 0 && (
                <AppText variant="caption" color={colors.textSecondary} style={styles.seccion}>
                  {tipo === 'INCOME' ? 'Ingresos' : 'Gastos'}
                </AppText>
              )}
              {gastos.map((c) => fila(c))}
              {deAhorro.length > 0 && (
                <AppText variant="caption" style={[styles.seccion, { color: VERDE_AHORRO }]}>Ahorros (meter plata)</AppText>
              )}
              {deAhorro.map((c) => fila(c))}
              {filtradas.length === 0 && (
                <AppText variant="body" color={colors.textMuted} style={{ padding: 16, textAlign: 'center' }}>
                  No hay categorías con ese nombre
                </AppText>
              )}
            </ScrollView>
          </View>
        </View>
      </Modal>

      <Modal visible={eligiendoFuente} transparent animationType="slide" onRequestClose={() => setEligiendoFuente(false)}>
        <View style={styles.fondo}>
          <TouchableOpacity style={{ flex: 1 }} onPress={() => setEligiendoFuente(false)} accessibilityRole="button" accessibilityLabel="Cerrar" />
          <View style={[styles.hojaAlta, { backgroundColor: colors.surface, paddingBottom: insets.bottom + 12 }]}>
            <AppText variant="subtitle">¿Con qué se pagó?</AppText>
            <ScrollView>
              {opcionFuente(null, 'Fondos del mes', 'Lo del salario: baja lo libre para gastar', 'wallet', colors.primary)}
              {ahorros.filter((a) => a.id !== String(categoria?.id)).length > 0 && (
                <AppText variant="caption" style={[styles.seccion, { color: VERDE_AHORRO }]}>Ahorros</AppText>
              )}
              {ahorros.filter((a) => a.id !== String(categoria?.id)).map((a) =>
                opcionFuente(`ahorro:${a.id}`, a.nombre, `Hay ${formatCurrency(a.saldo)} · no baja lo del mes`, 'piggy-bank', VERDE_AHORRO))}
              {tarjetas.length > 0 && (
                <AppText variant="caption" color={colors.textSecondary} style={styles.seccion}>Tarjetas de crédito</AppText>
              )}
              {tarjetas.map((t) =>
                opcionFuente(`tarjeta:${t.id}`, t.name, t.owed > 0 ? `Debes ${formatCurrency(t.owed)}` : 'Al día',
                  'credit-card', t.color || colors.textSecondary))}
              {conTarjeta && !tarjetaElegida && opcionFuente(`tarjeta:${idFuente}`, 'Con tarjeta', 'La tarjeta con la que se anotó',
                'credit-card', colors.textSecondary)}
            </ScrollView>
          </View>
        </View>
      </Modal>

      <Calendario visible={eligiendoFecha} fecha={fecha} onElegir={setFecha} onCerrar={() => setEligiendoFecha(false)} />

      <ConfirmarDescarte visible={descartando} onSeguir={() => { salidaPendiente.current = null; setDescartando(false); }} onDescartar={salir}
        mensaje={esEdicion ? 'Los cambios no se han guardado. Si sales ahora, se pierden.' : undefined} />
    </View>
  );
};

const styles = StyleSheet.create({
  pantalla: { flex: 1 },
  titulo: { flex: 1, flexDirection: 'row', alignItems: 'center', gap: 6, minHeight: 44 },
  padre: { flexDirection: 'column', alignItems: 'flex-start', justifyContent: 'center', gap: 2, paddingVertical: 8 },
  monto: { paddingHorizontal: 16, paddingBottom: 14, gap: 2 },
  filaMonto: { flexDirection: 'row', alignItems: 'center', gap: 4 },
  cerrar: { width: 44, height: 44, alignItems: 'center', justifyContent: 'center', marginLeft: -10 },
  fechaCabecera: { minHeight: 44, paddingHorizontal: 12, flexDirection: 'row', alignItems: 'center', gap: 6, borderRadius: 22 },
  campos: { paddingHorizontal: 16, paddingTop: 12, gap: 8 },
  campo: { flexDirection: 'row', alignItems: 'center', gap: 10, minHeight: 52, paddingHorizontal: 12, borderRadius: 14, borderWidth: 1 },
  recientes: { flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', gap: 8 },
  chip: { flexDirection: 'row', alignItems: 'center', gap: 6, minHeight: 44, paddingHorizontal: 12, borderRadius: 22 },
  cuota: { minWidth: 44, minHeight: 44, borderRadius: 22, alignItems: 'center', justifyContent: 'center', paddingHorizontal: 10 },
  segmento: { flexDirection: 'row', borderRadius: 24, padding: 2 },
  opcion: { minHeight: 44, paddingHorizontal: 12, borderRadius: 22, justifyContent: 'center' },
  punto: { alignItems: 'center', justifyContent: 'center' },
  nota: { marginHorizontal: 0, padding: 12, borderRadius: 12, fontSize: 16 },
  fondo: { flex: 1, backgroundColor: 'rgba(0,0,0,0.6)' },
  hojaAlta: { maxHeight: '80%', padding: 16, gap: 10, borderTopLeftRadius: 24, borderTopRightRadius: 24 },
  fila: { flexDirection: 'row', alignItems: 'center', gap: 12, minHeight: 52, paddingVertical: 8, borderBottomWidth: StyleSheet.hairlineWidth },
  seccion: { marginTop: 12, marginBottom: 4, fontWeight: '800', textTransform: 'uppercase', letterSpacing: 0.5 },
});

export default AnotarScreen;
