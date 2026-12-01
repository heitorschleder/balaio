import type { LucideIcon } from 'lucide-react-native';
import { View } from 'react-native';

import { colors } from '../theme';

/** The icon scale: 16 inline with small text, 20 in buttons and rows, 24 in tabs and empty states. */
export const ICON_SIZE = { sm: 16, md: 20, lg: 24 } as const;

/** Lucide's 2 px stroke is heavy at 16–20 px; 1.75 matches the web kit (Trama). */
const STROKE = 1.75;

type Props = {
  icon: LucideIcon;
  size?: keyof typeof ICON_SIZE;
  color?: string;
  /** Spoken name. Leave it out when a visible label sits next to the icon: the icon is then hidden. */
  label?: string;
  testID?: string;
};

export function Icon({ icon: Glyph, size = 'md', color = colors.text, label, testID }: Props) {
  const px = ICON_SIZE[size];
  const a11y = label
    ? { accessible: true, accessibilityRole: 'image' as const, accessibilityLabel: label }
    : { 'aria-hidden': true, accessibilityElementsHidden: true, importantForAccessibility: 'no-hide-descendants' as const };
  return (
    <View testID={testID} style={{ width: px, height: px }} {...a11y}>
      <Glyph size={px} color={color} strokeWidth={STROKE} absoluteStrokeWidth={false} />
    </View>
  );
}
