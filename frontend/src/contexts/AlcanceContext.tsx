import React, { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import { AppState } from 'react-native';
import { useAuth } from './AuthContext';
import { householdService } from '../services/householdService';
import { Alcance } from '../services/estadoService';
import { getStartOfPeriod, getEndOfPeriod, navigatePeriod } from '../utils/periodUtils';

/*
 * Lo que todas las pantallas comparten: de QUIEN se habla (el hogar, Andy o
 * Samy) y de QUE periodo. Antes cada pantalla calculaba su periodo una vez al
 * montarse, y al cambiar el dia de corte del 1 al 28 seguian ensenando el
 * periodo viejo hasta recargar. Aqui el periodo se recalcula cuando cambia el
 * dia de corte, y al cambiar de pantalla no se pierde lo elegido.
 */

export interface Miembro {
  userId: number;
  nombre: string;
}

interface Valor {
  alcance: Alcance;
  setAlcance: (a: Alcance) => void;
  miembros: Miembro[];
  nombreDe: (userId?: number | string) => string;
  etiquetaAlcance: string;
  corte: number;
  periodo: { inicio: string; fin: string };
  anterior: () => void;
  siguiente: () => void;
  puedeSeguir: boolean;
  irAHoy: () => void;
  recargarMiembros: () => void;
}

const Contexto = createContext<Valor | null>(null);

/* Hasta tres periodos hacia adelante: lo suficiente para planear, sin dejar
   navegar a un futuro donde nada esta generado. */
const PERIODOS_FUTUROS = 3;

export const AlcanceProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const { user } = useAuth();
  const corte = user?.budgetStartDay || 1;
  /* Al entrar se ve lo PROPIO: lo que yo pago y me toca. El hogar y la pareja
     estan a un toque en el selector. Al cambiar de usuario (cerrar sesion y
     entrar como la otra persona) vuelve a empezar en lo suyo. */
  const propio = (): Alcance => (user ? { tipo: 'PERSONA', userId: Number(user.userId) } : { tipo: 'HOGAR' });
  const [alcance, setAlcance] = useState<Alcance>(propio);
  useEffect(() => { setAlcance(propio()); }, [user?.userId]); // eslint-disable-line react-hooks/exhaustive-deps
  const [miembros, setMiembros] = useState<Miembro[]>([]);
  const [inicio, setInicio] = useState(() => getStartOfPeriod(corte, new Date()));
  /* El periodo que corre HOY. No basta calcularlo al montar: la pestana del
     celular queda viva dias, y al pasar el dia de corte el Inicio seguia
     llamando "actual" al periodo viejo mientras Anotar ya guardaba con la fecha
     de hoy: el gasto recien anotado "no aparecia". */
  const [vigente, setVigente] = useState(() => getStartOfPeriod(corte, new Date()));
  const vigenteRef = useRef(vigente);

  useEffect(() => {
    const hoy = getStartOfPeriod(corte, new Date());
    vigenteRef.current = hoy;
    setVigente(hoy);
    setInicio(hoy);
  }, [corte]);

  useEffect(() => {
    /* Al volver a primer plano: si cambio el periodo vigente y la persona
       estaba mirando el vigente, se le lleva al nuevo. Si estaba revisando otro
       periodo a proposito, se le deja donde estaba. */
    const sub = AppState.addEventListener('change', (estado) => {
      if (estado !== 'active') return;
      const hoy = getStartOfPeriod(corte, new Date());
      const antes = vigenteRef.current;
      if (hoy === antes) return;
      vigenteRef.current = hoy;
      setVigente(hoy);
      setInicio((i) => (i === antes ? hoy : i));
    });
    return () => sub.remove();
  }, [corte]);

  const recargarMiembros = useCallback(async () => {
    if (!user) return;
    try {
      const r = await householdService.getByUser(user.userId);
      const lista = r.correct && r.object ? r.object.flatMap((h) => h.members) : [];
      const unicos = lista.filter((m, i) => lista.findIndex((x) => x.userId === m.userId) === i);
      setMiembros(unicos.map((m) => ({
        userId: m.userId,
        nombre: m.displayName || (String(m.userId) === String(user.userId) ? user.name : `Persona ${m.userId}`),
      })));
    } catch {
      setMiembros([]);
    }
  }, [user]);

  useEffect(() => { recargarMiembros(); }, [recargarMiembros]);

  const nombreDe = useCallback((userId?: number | string) => {
    if (userId === undefined || userId === null) return '';
    return miembros.find((m) => String(m.userId) === String(userId))?.nombre || '';
  }, [miembros]);

  const limite = useMemo(() => {
    let p = vigente;
    for (let i = 0; i < PERIODOS_FUTUROS; i++) p = navigatePeriod(p, corte, 'next').start;
    return p;
  }, [corte, vigente]);

  const valor: Valor = {
    alcance,
    setAlcance,
    miembros,
    nombreDe,
    etiquetaAlcance: alcance.tipo === 'HOGAR' ? 'Hogar' : nombreDe(alcance.userId) || 'Yo',
    corte,
    periodo: { inicio, fin: getEndOfPeriod(corte, inicio) },
    anterior: () => setInicio(navigatePeriod(inicio, corte, 'prev').start),
    siguiente: () => { if (inicio < limite) setInicio(navigatePeriod(inicio, corte, 'next').start); },
    puedeSeguir: inicio < limite,
    irAHoy: () => setInicio(getStartOfPeriod(corte, new Date())),
    recargarMiembros,
  };
  return <Contexto.Provider value={valor}>{children}</Contexto.Provider>;
};

export function useAlcance(): Valor {
  const v = useContext(Contexto);
  if (!v) throw new Error('useAlcance fuera de AlcanceProvider');
  return v;
}

/** Igual que useAlcance, pero sin lanzar fuera del proveedor (pantallas que tambien se prueban solas). */
export function useAlcanceOpcional(): Valor | null {
  return useContext(Contexto);
}
