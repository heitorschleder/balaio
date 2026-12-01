import type { LucideIcon } from 'lucide-react-native';
import { RotateCw } from 'lucide-react-native';
import { ActivityIndicator, StyleSheet, Text, View } from 'react-native';

import { colors, space, text, weight } from '../theme';
import { Button } from './Button';
import { Icon } from './Icon';
import { Notice } from './Notice';

export function Loading({ label }: { label: string }) {
  return (
    <View style={styles.center}>
      <ActivityIndicator color={colors.accent} accessibilityLabel={label} />
    </View>
  );
}

export function LoadError({ message, onRetry }: { message: string; onRetry: () => void }) {
  return (
    <View style={styles.box}>
      <Notice tone="error">{message}</Notice>
      <Button label="Try again" icon={RotateCw} variant="secondary" onPress={onRetry} />
    </View>
  );
}

type EmptyProps = {
  icon: LucideIcon;
  title: string;
  /** What to do about it. */
  children: string;
  action?: { label: string; icon?: LucideIcon; onPress: () => void };
};

/** What is missing, why, and the one thing the courier can do about it. */
export function EmptyState({ icon, title, children, action }: EmptyProps) {
  return (
    <View style={styles.empty}>
      <View style={styles.emptyIcon}>
        <Icon icon={icon} size="lg" color={colors.textMuted} />
      </View>
      <Text accessibilityRole="header" style={styles.emptyTitle}>
        {title}
      </Text>
      <Text style={styles.emptyText}>{children}</Text>
      {action && <Button label={action.label} icon={action.icon} variant="secondary" onPress={action.onPress} />}
    </View>
  );
}

const styles = StyleSheet.create({
  center: { flex: 1, alignItems: 'center', justifyContent: 'center', padding: space(6) },
  box: { padding: space(4), gap: space(3) },
  empty: { alignItems: 'center', paddingVertical: space(10), paddingHorizontal: space(6), gap: space(2) },
  emptyIcon: {
    width: 48,
    height: 48,
    borderRadius: 24,
    backgroundColor: colors.surfaceMuted,
    alignItems: 'center',
    justifyContent: 'center',
    marginBottom: space(1),
  },
  emptyTitle: { fontSize: text.lg, fontWeight: weight.semibold, color: colors.text, textAlign: 'center' },
  emptyText: { fontSize: text.md, color: colors.textMuted, textAlign: 'center', maxWidth: 320, marginBottom: space(2) },
});
