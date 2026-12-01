import Svg, { Path } from 'react-native-svg';

import { colors } from '../theme';

/**
 * The Balaio logo mark, the woven basket from the web app (apps/web/components/BalaioMark.tsx), same
 * paths and stroke. Decorative: the word "Balaio" is always written beside it.
 */
export function BalaioMark({ size = 24, color = colors.accent }: { size?: number; color?: string }) {
  return (
    <Svg
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke={color}
      strokeWidth={1.75}
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden
      accessibilityElementsHidden
      importantForAccessibility="no-hide-descendants"
    >
      <Path d="M7 9.5a5 5 0 0 1 10 0" />
      <Path d="M3 9.5h18l-2.2 10.2a1.6 1.6 0 0 1-1.6 1.3H6.8a1.6 1.6 0 0 1-1.6-1.3z" />
      <Path d="M4.2 13.5h15.6M5 17.5h14" />
      <Path d="M9 9.5l.8 11.5M15 9.5l-.8 11.5" />
    </Svg>
  );
}
