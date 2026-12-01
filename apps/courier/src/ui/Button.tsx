import type { LucideIcon } from 'lucide-react-native';
import { Pressable, StyleSheet, Text } from 'react-native';

import { colors, controlHeight, controlHeightLarge, radius, space, text, weight } from '../theme';
import { Icon } from './Icon';

type Variant = 'primary' | 'secondary' | 'danger';

type Props = {
  label: string;
  onPress: () => void;
  variant?: Variant;
  /** `large` is for the one next step on a screen (sign in, pickup, delivered): a thumb-sized target. */
  size?: 'regular' | 'large';
  /** Drawn before the label; the label stays the button's name. */
  icon?: LucideIcon;
  disabled?: boolean;
  /** Spoken name when the visible label alone is ambiguous (e.g. one Claim button per row). */
  accessibilityLabel?: string;
};

const LABEL_COLOR: Record<Variant, string> = {
  primary: colors.textInverse,
  secondary: colors.text,
  danger: colors.dangerFg,
};

export function Button({
  label,
  onPress,
  variant = 'primary',
  size = 'regular',
  icon,
  disabled = false,
  accessibilityLabel,
}: Props) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={accessibilityLabel}
      accessibilityState={{ disabled }}
      disabled={disabled}
      onPress={onPress}
      style={({ pressed }) => [
        styles.base,
        size === 'large' && styles.large,
        styles[variant],
        pressed && !disabled && (variant === 'primary' ? styles.primaryPressed : styles.pressed),
        disabled && styles.disabled,
      ]}
    >
      {icon && <Icon icon={icon} size={size === 'large' ? 'lg' : 'md'} color={LABEL_COLOR[variant]} />}
      <Text style={[styles.label, size === 'large' && styles.largeLabel, { color: LABEL_COLOR[variant] }]}>{label}</Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  base: {
    minHeight: controlHeight,
    paddingHorizontal: space(4),
    borderRadius: radius,
    borderWidth: 1,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: space(2),
  },
  large: { minHeight: controlHeightLarge },
  primary: { backgroundColor: colors.accent, borderColor: colors.accent },
  primaryPressed: { backgroundColor: colors.accentPressed, borderColor: colors.accentPressed },
  secondary: { backgroundColor: colors.surface, borderColor: colors.borderStrong },
  danger: { backgroundColor: colors.surface, borderColor: colors.borderStrong },
  pressed: { backgroundColor: colors.surfaceMuted },
  disabled: { opacity: 0.55 },
  label: { fontSize: text.md, fontWeight: weight.semibold },
  largeLabel: { fontSize: text.lg },
});
