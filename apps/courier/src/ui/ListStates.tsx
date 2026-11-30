import { ActivityIndicator, StyleSheet, Text, View } from 'react-native';

import { colors, space, text } from '../theme';
import { Button } from './Button';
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
      <Button label="Try again" variant="secondary" onPress={onRetry} />
    </View>
  );
}

export function Empty({ children }: { children: string }) {
  return (
    <View style={styles.box}>
      <Text style={styles.empty}>{children}</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  center: { flex: 1, alignItems: 'center', justifyContent: 'center', padding: space(6) },
  box: { padding: space(4), gap: space(3) },
  empty: { fontSize: text.md, color: colors.textMuted },
});
