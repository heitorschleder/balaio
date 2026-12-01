import { StyleSheet, Text, View } from 'react-native';

import { colors, space, text, weight } from '../theme';
import { timeOfDay } from './format';
import { Icon } from './Icon';
import type { StepState, TimelineStep } from './timeline';

const DOT: Record<StepState, { bg: string; fg: string; border: string }> = {
  done: { bg: colors.successBg, fg: colors.successFg, border: colors.successBg },
  current: { bg: colors.accent, fg: colors.textInverse, border: colors.accent },
  next: { bg: colors.surface, fg: colors.textMuted, border: colors.borderStrong },
  failed: { bg: colors.dangerBg, fg: colors.dangerFg, border: colors.dangerBg },
};

const DOT_SIZE = 32;

/**
 * Claimed → picked up → delivered, one list item per step, read as one sentence ("Picked up, current step, 14:05").
 * The role matters on the web: react-native-web renders <li>, and screen readers ignore a name on a plain <div>.
 */
export function StepTimeline({ steps }: { steps: TimelineStep[] }) {
  if (steps.length === 0) return null;
  return (
    <View accessibilityRole="list" style={styles.list}>
      {steps.map((step, i) => {
        const dot = DOT[step.state];
        const last = i === steps.length - 1;
        return (
          <View
            key={step.key}
            accessible
            accessibilityRole="listitem"
            accessibilityLabel={step.at ? `${step.spoken}, ${timeOfDay(step.at)}` : step.spoken}
            style={styles.row}
          >
            <View style={styles.rail}>
              <View style={[styles.dot, { backgroundColor: dot.bg, borderColor: dot.border }]}>
                <Icon icon={step.icon} size="sm" color={dot.fg} />
              </View>
              {!last && <View style={[styles.line, step.state === 'done' && styles.lineDone]} />}
            </View>
            <View style={[styles.body, !last && styles.bodySpaced]}>
              <Text
                style={[
                  styles.label,
                  step.state === 'next' && styles.labelNext,
                  step.state === 'failed' && styles.labelFailed,
                ]}
              >
                {step.label}
              </Text>
              {(step.at || step.detail) && (
                <Text style={styles.meta}>{[step.detail, step.at && timeOfDay(step.at)].filter(Boolean).join(' · ')}</Text>
              )}
            </View>
          </View>
        );
      })}
    </View>
  );
}

const styles = StyleSheet.create({
  list: { gap: 0 },
  row: { flexDirection: 'row', gap: space(3) },
  rail: { width: DOT_SIZE, alignItems: 'center' },
  dot: {
    width: DOT_SIZE,
    height: DOT_SIZE,
    borderRadius: DOT_SIZE / 2,
    borderWidth: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
  line: { flex: 1, width: 2, minHeight: space(4), backgroundColor: colors.border },
  lineDone: { backgroundColor: colors.successFg },
  body: { flex: 1, minHeight: DOT_SIZE, justifyContent: 'center', gap: 2 },
  bodySpaced: { paddingBottom: space(4) },
  label: { fontSize: text.md, fontWeight: weight.semibold, color: colors.text },
  labelNext: { color: colors.textMuted, fontWeight: weight.medium },
  labelFailed: { color: colors.dangerFg },
  meta: { fontSize: text.sm, color: colors.textMuted },
});
