import { StyleSheet, Text, View } from 'react-native';

import { colors, radius, space, text } from '../theme';

type Tone = 'error' | 'warning' | 'info' | 'success';

const TONES: Record<Tone, { bg: string; fg: string }> = {
  error: { bg: colors.dangerBg, fg: colors.dangerFg },
  warning: { bg: colors.warningBg, fg: colors.warningFg },
  info: { bg: colors.infoBg, fg: colors.infoFg },
  success: { bg: colors.successBg, fg: colors.successFg },
};

/** An inline message; errors are announced to screen readers. */
export function Notice({ tone, children }: { tone: Tone; children: string }) {
  const { bg, fg } = TONES[tone];
  return (
    <View
      accessibilityRole={tone === 'error' ? 'alert' : undefined}
      accessibilityLiveRegion="polite"
      style={[styles.box, { backgroundColor: bg }]}
    >
      <Text style={[styles.text, { color: fg }]}>{children}</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  box: { borderRadius: radius, paddingVertical: space(2), paddingHorizontal: space(3) },
  text: { fontSize: text.md, lineHeight: 20 },
});
