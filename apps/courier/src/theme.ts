/**
 * Balaio design tokens, the same values as the web app (apps/web/app/tokens.css): warm greys carry the
 * interface, one deep ochre accent marks actions and focus, status colours always travel with a label.
 */
export const colors = {
  bg: '#f7f6f4',
  surface: '#ffffff',
  surfaceMuted: '#f1efec',
  border: '#dcd8d2',
  borderStrong: '#bdb7ae',
  text: '#22201d',
  textMuted: '#5e5850',
  textInverse: '#ffffff',
  accent: '#8a4a10',
  accentPressed: '#6f3b0c',
  accentSubtle: '#f6ece1',
  focus: '#a85a14',
  successBg: '#e4f2e7',
  successFg: '#1d5e2c',
  warningBg: '#fbf0d9',
  warningFg: '#7a4b00',
  dangerBg: '#fbe5e3',
  dangerFg: '#8f1f17',
  infoBg: '#e5edf7',
  infoFg: '#1f4a7a',
  neutralBg: '#ecebe8',
  neutralFg: '#45413b',
} as const;

/** 4 px spacing scale: space(4) = 16. */
export const space = (steps: number) => steps * 4;

export const text = { xs: 12, sm: 13, md: 14, lg: 16, xl: 20 } as const;

export const weight = { regular: '400', medium: '500', semibold: '600' } as const;

export const radius = 4;

/** Touch targets on a phone are bigger than the web's 32 px controls. */
export const controlHeight = 44;

/** The step a courier takes next (claim, pickup, delivered) is one thumb-sized button. */
export const controlHeightLarge = 56;

/** One elevation level for cards; menus and sheets are not used. Subtle, warm, never a glow. */
export const shadow = {
  card: {
    shadowColor: '#22201d',
    shadowOpacity: 0.08,
    shadowRadius: 3,
    shadowOffset: { width: 0, height: 1 },
    elevation: 1,
  },
} as const;

export const mono = { fontFamily: 'Menlo, Consolas, monospace' } as const;
