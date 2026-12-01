/**
 * The Balaio logo mark: a woven basket (a "balaio") drawn in one colour (currentColor) so it follows
 * the text it sits next to. Decorative: the word "Balaio" is always written beside it.
 */
export function BalaioMark({ size = 24 }: { size?: number }) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.75"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      focusable="false"
    >
      <path d="M7 9.5a5 5 0 0 1 10 0" />
      <path d="M3 9.5h18l-2.2 10.2a1.6 1.6 0 0 1-1.6 1.3H6.8a1.6 1.6 0 0 1-1.6-1.3z" />
      <path d="M4.2 13.5h15.6M5 17.5h14" />
      <path d="M9 9.5l.8 11.5M15 9.5l-.8 11.5" />
    </svg>
  );
}
