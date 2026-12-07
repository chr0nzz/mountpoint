import { ref } from 'vue'

export const ACCENTS = {
  "mint": {
    "bg": "#A5E1C2",
    "glyph": "#1E5245",
    "light": "#0D9488",
    "dark": "#5EEAD4"
  },
  "blue": {
    "bg": "#B9D7FF",
    "glyph": "#1D4E8F",
    "light": "#0A6CFF",
    "dark": "#4DA3FF"
  },
  "indigo": {
    "bg": "#C9CCFF",
    "glyph": "#33358F",
    "light": "#4F46E5",
    "dark": "#8B9BFF"
  },
  "violet": {
    "bg": "#DCC9FF",
    "glyph": "#4B2A8A",
    "light": "#7C3AED",
    "dark": "#C3A3FF"
  },
  "coral": {
    "bg": "#FFC9C2",
    "glyph": "#8E2F2A",
    "light": "#E5484D",
    "dark": "#FF8F80"
  },
  "amber": {
    "bg": "#FFE0A3",
    "glyph": "#7A4A08",
    "light": "#B45309",
    "dark": "#FFC53D"
  },
  "lime": {
    "bg": "#D6EDA8",
    "glyph": "#3F5E12",
    "light": "#4D7C0F",
    "dark": "#B8E65A"
  },
  "graphite": {
    "bg": "#E4E6EA",
    "glyph": "#1F2328",
    "light": "#1F2328",
    "dark": "#E4E6EA"
  }
} as const

export type AccentName = keyof typeof ACCENTS

export const DEFAULT_ACCENT: AccentName = 'mint'

export const currentAccent = ref<AccentName>(DEFAULT_ACCENT)

const TEMPLATE = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 1024 1024\"><rect x=\"0\" y=\"0\" rx=\"230\" ry=\"230\" fill=\"{bg}\" /><rect x=\"494\" y=\"656\" width=\"36\" height=\"90\" fill=\"{glyph}\" /><rect x=\"355\" y=\"732\" width=\"314\" height=\"32\" rx=\"16\" ry=\"16\" fill=\"{glyph}\" /><circle cx=\"512\" cy=\"748\" r=\"42\" fill=\"{glyph}\" /><path d=\"M 314 234 H 426 C 444 234 456 244 468 258 L 484 276 C 494 287 506 292 522 292 H 710 C 742 292 768 318 768 350 V 610 C 768 642 742 668 710 668 H 314 C 282 668 256 642 256 610 V 292 C 256 260 282 234 314 234 Z\" fill=\"{glyph}\" /><path d=\"M 294 366 C 294 345 311 330 332 330 H 692 C 713 330 730 345 730 366 C 722 362 710 360 694 360 H 330 C 314 360 302 362 294 366 Z\" fill=\"#FFFFFF\" /><g fill=\"#FFFFFF\"><rect x=\"328\" y=\"489\" width=\"32\" height=\"38\" rx=\"16\" ry=\"16\" /><rect x=\"384\" y=\"472\" width=\"32\" height=\"72\" rx=\"16\" ry=\"16\" /><rect x=\"440\" y=\"435\" width=\"32\" height=\"146\" rx=\"16\" ry=\"16\" /><rect x=\"496\" y=\"462\" width=\"32\" height=\"92\" rx=\"16\" ry=\"16\" /><rect x=\"552\" y=\"435\" width=\"32\" height=\"146\" rx=\"16\" ry=\"16\" /><rect x=\"608\" y=\"462\" width=\"32\" height=\"92\" rx=\"16\" ry=\"16\" /><rect x=\"664\" y=\"489\" width=\"32\" height=\"38\" rx=\"16\" ry=\"16\" /></g></svg>"

export function iconSvg(name: AccentName): string {
  const a = ACCENTS[name]
  return TEMPLATE.replaceAll('{bg}', a.bg).replaceAll('{glyph}', a.glyph)
}

export function iconUrl(name: AccentName): string {
  return 'data:image/svg+xml,' + encodeURIComponent(iconSvg(name))
}

export function isAccent(value: unknown): value is AccentName {
  return typeof value === 'string' && value in ACCENTS
}

export function applyAccent(name: AccentName) {
  currentAccent.value = name
  document.documentElement.dataset.accent = name
  const link = document.querySelector<HTMLLinkElement>('link[rel="icon"]')
  if (link) link.href = iconUrl(name)
}
