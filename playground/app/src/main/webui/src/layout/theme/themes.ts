/** The colours of each are in styles/themes.css, for the light and the dark mode. */
export const THEMES = {
  graphite: 'Neutral greys, a dark header, amber for what is chosen',
  harbour: 'Cool greys, a navy header, teal',
  iris: 'White and violet, a light header, round corners',
  blueprint: 'Blues of a technical drawing, square, titles in monospace',
  fjord: 'Soft and muted blues, a light header, a dark mode that isn’t black',
}
export type Theme = keyof typeof THEMES
export const THEME_NAMES = Object.keys(THEMES) as Theme[]
