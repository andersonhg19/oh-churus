import React, { useState, useEffect, useCallback } from 'react';
import { View, StyleSheet, ScrollView, TouchableOpacity } from 'react-native';
import { useTheme } from '../../contexts/ThemeContext';
import { useToast } from '../../contexts/ToastContext';
import { useAuth } from '../../contexts/AuthContext';
import { householdService } from '../../services/householdService';
import AppText from '../../components/atoms/Text';
import Input from '../../components/atoms/Input';
import Button from '../../components/atoms/Button';
import ColorPicker from '../../components/molecules/ColorPicker';
import IconPicker from '../../components/molecules/IconPicker';
import ParentCategoryPicker from '../../components/molecules/ParentCategoryPicker';
import { spacing } from '../../theme';
import { confirmarBorrado } from '../../utils/confirmar';
import { useAccionUnica } from '../../hooks/useAccionUnica';
import { validateRequired } from '../../utils/validators';
import { categoryService } from '../../services/categoryService';
import { Category, CategoryTree, CategoryType } from '../../types';
import type { NativeStackScreenProps } from '@react-navigation/native-stack';
import { mensajeDelServidor } from '../../utils/mensajes';
import { TOPE_DE_LISTA } from '../../utils/listas';

type CategoriesStackParamList = {
  CategoriesList: undefined;
  CategoryForm: { category?: CategoryTree };
};

type Props = NativeStackScreenProps<CategoriesStackParamList, 'CategoryForm'>;

/** Minusculas, sin tildes y sin espacios de sobra: "  Café " y "cafe" son iguales. */
export const normalizarNombre = (n: string) =>
  (n || '').normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase().replace(/\s+/g, ' ').trim();

/** La categoria activa del mismo nivel (mismo padre) que ya tiene ese nombre, si la hay. */
export const buscarNombreRepetido = (
  lista: Category[], nombre: string, parentId: string | null | undefined, idPropio: string | null,
): Category | undefined => {
  const buscado = normalizarNombre(nombre);
  if (!buscado) return undefined;
  const padre = parentId ? String(parentId) : '';
  return lista.find((c) => c.active !== false
    && String(c.id) !== String(idPropio ?? '')
    && (c.parentId ? String(c.parentId) : '') === padre
    && normalizarNombre(c.name) === buscado);
};

const CategoryFormScreen: React.FC<Props> = ({ navigation, route }) => {
  const { colors } = useTheme();
  const { showToast } = useToast();
  const { user } = useAuth();
  const existing = route.params?.category;
  const isEdit = !!existing;

  const [name, setName] = useState(existing?.name || '');
  const [description, setDescription] = useState(existing?.description || '');
  const [type, setType] = useState<CategoryType>(existing?.type || 'EXPENSE');
  const [parentId, setParentId] = useState<string | null>(
    existing?.parentId || null
  );
  const [icon, setIcon] = useState(existing?.icon || '');
  const [color, setColor] = useState(existing?.color || '');
  const [shared, setShared] = useState(!!existing?.householdId);
  const [reembolsable, setReembolsable] = useState(!!existing?.reimbursable);
  const [householdId, setHouseholdId] = useState<number | null>(null);

  /*
   * Si el hogar no carga, el selector Personal/Compartida desaparece sin
   * explicacion y la categoria se guarda como personal creyendo el usuario que
   * la comparte. Se avisa por toast y no con pantalla de error: el resto del
   * formulario sigue siendo perfectamente usable sin hogar.
   */
  useEffect(() => {
    const cargarHogar = async () => {
      if (!user) return;
      try {
        const res = await householdService.getByUser(user.userId);
        if (!res.correct) {
          showToast('error', 'Error', res.message || 'No se pudo cargar el hogar');
          return;
        }
        if (res.object && res.object.length > 0) {
          setHouseholdId(res.object[0].householdId);
        }
      } catch (err: any) {
        showToast('error', 'Error', mensajeDelServidor(err, 'No se pudo cargar el hogar'));
      }
    };
    cargarHogar();
  }, [user, showToast]);

  // Borrar una categoria arrastra sus movimientos: nunca al primer toque.
  const handleDelete = () =>
    confirmarBorrado(`la categoría "${existing?.name || ''}"`, () => { borrar(); });

  const borrarCategoria = useCallback(async () => {
    if (!existing) return;
    try {
      const res = await categoryService.delete(String(existing.id));
      if (res.correct) {
        navigation.goBack();
      } else {
        showToast('error', 'Error', res.message);
      }
    } catch (err: any) {
      showToast('error', 'Error', mensajeDelServidor(err, 'No se pudo eliminar'));
    }
  }, [existing, navigation, showToast]);

  const { ejecutando: borrando, ejecutar: borrar } = useAccionUnica(borrarCategoria);

  const guardarCategoria = useCallback(async () => {
    const error = validateRequired(name, 'Nombre de la categoría');
    if (error) {
      showToast('warning', 'Revisa el dato', error);
      return;
    }
    /* "casa" y "Casa" (o "Cafe" y "Café") son la misma categoria para una
       persona: se avisa antes de crear la segunda. El backend tambien lo
       valida; si no se puede consultar la lista, decide el. */
    try {
      const r = await categoryService.getAll({ userId: user?.userId, page: 0, size: TOPE_DE_LISTA });
      const lista: Category[] = (r?.correct && r.object?.list) || [];
      const repetida = buscarNombreRepetido(lista, name, parentId, isEdit ? String(existing.id) : null);
      if (repetida) {
        showToast('warning', 'Ese nombre ya existe',
          `Ya tienes la categoría "${repetida.name}". Usa otro nombre o edita la que ya existe.`);
        return;
      }
    } catch {
      /* Sin la lista no se puede comparar aqui: lo valida el servidor. */
    }
    try {
      const data: any = {
        ...(isEdit && { id: existing.id }),
        userId: user?.userId,
        name: name.trim(),
        description: description.trim() || undefined,
        type,
        parentId: parentId || undefined,
        icon: icon || undefined,
        color: color || undefined,
        householdId: shared && householdId ? householdId : null,
        reimbursable: reembolsable,
      };
      const res = await categoryService.save(data);
      if (res.correct) {
        navigation.goBack();
      } else {
        showToast('error', 'Error', res.message);
      }
    } catch (err: any) {
      showToast('error', 'Error', mensajeDelServidor(err, 'No se pudo guardar'));
    }
  }, [name, description, type, parentId, icon, color, shared, householdId, reembolsable, isEdit, existing, user, navigation, showToast]);

  const { ejecutando: guardando, ejecutar: handleSave } = useAccionUnica(guardarCategoria);

  return (
    <ScrollView
      style={[styles.container, { backgroundColor: colors.background }]}
      contentContainerStyle={styles.content}
      keyboardShouldPersistTaps="handled"
    >
      <AppText variant="subtitle" style={styles.title}>
        {isEdit ? 'Editar Categoría' : 'Nueva Categoría'} 🐿️
      </AppText>

      <Input
        label="Nombre"
        value={name}
        onChangeText={setName}
        placeholder="Nombre de la categoría"
      />
      <Input
        label="Descripción"
        value={description}
        onChangeText={setDescription}
        placeholder="Descripción (opcional)"
        multiline
      />

      {/* Tipo: Ingreso / Gasto */}
      <AppText variant="label" style={styles.typeLabel}>Tipo</AppText>
      <View style={styles.typeRow}>
        <TouchableOpacity
          style={[
            styles.typeBtn,
            {
              backgroundColor: type === 'INCOME' ? colors.income : colors.surface,
              borderColor: type === 'INCOME' ? colors.income : colors.border,
            },
          ]}
          onPress={() => setType('INCOME')}
          accessibilityRole="radio"
          accessibilityState={{ selected: type === 'INCOME' }}
          accessibilityLabel="Categoría de ingresos"
        >
          <AppText variant="body" color={type === 'INCOME' ? '#FFFFFF' : colors.text}>
            💰 Ingreso
          </AppText>
        </TouchableOpacity>
        <TouchableOpacity
          style={[
            styles.typeBtn,
            {
              backgroundColor: type === 'EXPENSE' ? colors.expense : colors.surface,
              borderColor: type === 'EXPENSE' ? colors.expense : colors.border,
            },
          ]}
          onPress={() => setType('EXPENSE')}
          accessibilityRole="radio"
          accessibilityState={{ selected: type === 'EXPENSE' }}
          accessibilityLabel="Categoría de gastos"
        >
          <AppText variant="body" color={type === 'EXPENSE' ? '#FFFFFF' : colors.text}>
            💸 Gasto
          </AppText>
        </TouchableOpacity>
      </View>

      {/* Compartida con el hogar */}
      {householdId && (
        <>
          <AppText variant="label" style={styles.typeLabel}>Alcance</AppText>
          <View style={styles.typeRow}>
            <TouchableOpacity
              style={[styles.typeBtn, {
                backgroundColor: !shared ? colors.primary : colors.surface,
                borderColor: !shared ? colors.primary : colors.border,
              }]}
              onPress={() => setShared(false)}
              accessibilityRole="radio"
              accessibilityState={{ selected: !shared }}
              accessibilityLabel="Solo para mí"
            >
              <AppText variant="body" color={!shared ? '#FFF' : colors.text}>👤 Personal</AppText>
            </TouchableOpacity>
            <TouchableOpacity
              style={[styles.typeBtn, {
                backgroundColor: shared ? colors.secondary : colors.surface,
                borderColor: shared ? colors.secondary : colors.border,
              }]}
              onPress={() => setShared(true)}
              accessibilityRole="radio"
              accessibilityState={{ selected: shared }}
              accessibilityLabel="Compartida con la casa"
            >
              <AppText variant="body" color={shared ? '#FFF' : colors.text}>🏠 Compartida</AppText>
            </TouchableOpacity>
          </View>
        </>
      )}

      {/* Categoría padre - picker visual */}
      <ParentCategoryPicker
        value={parentId}
        onChange={setParentId}
        excludeId={isEdit ? existing.id : undefined}
        filterType={type}
      />

      {/* Icono - picker visual con emojis */}
      <IconPicker
        value={icon}
        onChange={(key) => setIcon(key)}
      />

      {/* Color - picker visual con paleta */}
      <ColorPicker
        value={color}
        onChange={setColor}
      />

      {/* Preview */}
      {Boolean(icon || color || name) && (
        <View
          style={[styles.preview, { backgroundColor: colors.surface, borderColor: colors.border }]}
          /* El punto de color y el emoji no se oyen; lo unico que queda es el
             nombre suelto. Juntos dicen como va a quedar la categoria. */
          accessible
          accessibilityLabel={`Vista previa: ${name || 'sin nombre'}, ${type === 'INCOME' ? 'de ingresos' : 'de gastos'}`}
        >
          <AppText variant="caption" color={colors.textMuted} style={{ marginBottom: spacing.xs }}>
            Vista previa
          </AppText>
          <View style={styles.previewRow}>
            {color ? <View style={[styles.previewDot, { backgroundColor: color }]} /> : null}
            <AppText variant="body" color={colors.text}>
              {icon ? (ICON_EMOJIS[icon] || '📁') + ' ' : ''}{name || 'Nombre'}
            </AppText>
            <AppText variant="caption" color={type === 'INCOME' ? colors.income : colors.expense}>
              {type === 'INCOME' ? 'Ingreso' : 'Gasto'}
            </AppText>
          </View>
        </View>
      )}
      {type === 'EXPENSE' && (
        <>
          <TouchableOpacity
            testID="alternar-reembolsable"
            onPress={() => setReembolsable((antes) => !antes)}
            accessibilityRole="checkbox"
            accessibilityState={{ checked: reembolsable }}
            accessibilityLabel="Es dinero que me van a devolver"
            accessibilityHint="Si te pasas en esta categoría, el sobregiro no se te descuenta el mes que viene"
            style={[
              styles.interruptor,
              {
                backgroundColor: reembolsable ? colors.secondary : colors.surface,
                borderColor: reembolsable ? colors.secondary : colors.border,
              },
            ]}
          >
            <AppText variant="body" color={reembolsable ? '#FFFFFF' : colors.text}>
              {reembolsable ? '✓ ' : ''}Es dinero que me van a devolver
            </AppText>
          </TouchableOpacity>
          <AppText variant="caption" color={colors.textSecondary} style={styles.ayudaInterruptor}>
            Si te pasas en esta categoría, el sobregiro no se descuenta de lo que tienes para
            repartir el mes que viene. Para cosas como la cuenta del almuerzo del equipo, que
            la empresa te reembolsa.
          </AppText>
        </>
      )}


      <Button
        title={isEdit ? 'Actualizar' : 'Guardar'}
        onPress={handleSave}
        loading={guardando}
        disabled={borrando}
        size="large"
        style={styles.saveBtn}
      />
      {isEdit && (
        <Button
          title="Eliminar"
          accessibilityLabel={`Eliminar la categoría ${existing?.name || ''}`.trim()}
          onPress={handleDelete}
          loading={borrando}
          disabled={guardando}
          variant="danger"
          style={styles.deleteBtn}
        />
      )}
      <Button
        title="Cancelar"
        onPress={() => navigation.goBack()}
        variant="outline"
        style={styles.cancelBtn}
      />
    </ScrollView>
  );
};

const ICON_EMOJIS: Record<string, string> = {
  wallet: '👛', money: '💰', dollar: '💵', coin: '🪙', bank: '🏦',
  'credit-card': '💳', 'piggy-bank': '🐷', chart: '📈', 'bar-chart': '📊',
  percent: '💹', home: '🏠', key: '🔑', zap: '⚡', droplet: '💧',
  flame: '🔥', tool: '🔧', bulb: '💡', bed: '🛏️',
  'shopping-cart': '🛒', 'shopping-bag': '🛍️', coffee: '☕', pizza: '🍕',
  apple: '🍎', cooking: '🍳', cake: '🎂', wine: '🍷',
  car: '🚗', bus: '🚌', truck: '🚛', bike: '🚲', plane: '✈️',
  fuel: '⛽', navigation: '🧭', train: '🚆',
  briefcase: '💼', laptop: '💻', desktop: '🖥️', phone: '📱',
  mail: '📧', calendar: '📅', clock: '⏰', 'trending-up': '📈',
  heart: '❤️', hospital: '🏥', pill: '💊', thermometer: '🌡️',
  activity: '🩺', book: '📚', graduation: '🎓', award: '🏆', bookmark: '📖',
  film: '🎬', music: '🎵', tv: '📺', gamepad: '🎮', headphones: '🎧',
  party: '🎉', sports: '⚽', gym: '🏋️',
  gift: '🎁', pet: '🐾', baby: '👶', clothes: '👕', scissors: '✂️',
  star: '⭐', shield: '🛡️', squirrel: '🐿️',
};

const styles = StyleSheet.create({
  interruptor: {
    paddingVertical: spacing.sm,
    paddingHorizontal: spacing.md,
    borderRadius: 8,
    borderWidth: 1,
    alignItems: 'center',
    marginBottom: spacing.xs,
  },
  ayudaInterruptor: { marginBottom: spacing.md },
  container: { flex: 1 },
  content: { padding: spacing.xl, paddingBottom: spacing.xxl * 2 },
  title: { marginBottom: spacing.lg },
  typeLabel: { marginBottom: spacing.sm, marginLeft: spacing.xs },
  typeRow: {
    flexDirection: 'row',
    gap: spacing.sm,
    marginBottom: spacing.md,
  },
  typeBtn: {
    flex: 1,
    paddingVertical: spacing.sm + 4,
    borderRadius: 12,
    borderWidth: 1.5,
    alignItems: 'center',
  },
  preview: {
    padding: spacing.md,
    borderRadius: 12,
    borderWidth: 1,
    marginBottom: spacing.md,
  },
  previewRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.sm,
  },
  previewDot: { width: 16, height: 16, borderRadius: 8 },
  saveBtn: { marginTop: spacing.md },
  deleteBtn: { marginTop: spacing.sm },
  cancelBtn: { marginTop: spacing.sm },
});

export default CategoryFormScreen;
