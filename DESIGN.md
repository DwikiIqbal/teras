# Design: Teras — Pusat Pribadi (v3 · Siluet Studio + v2 Klasik)

## Visual Direction & Brand Mark
- **Brand Logo (Locked):** Arch-and-stairs geometric mark in `android/app/src/main/res/drawable/ic_teras_logo.xml` and `res/mipmap*`. Never revert or alter.
- **UI Style Modes (`UiStyle` in `Kustomisasi`):**
  - **Siluet Studio (default, v3):** Editorial Bento cards with crisp `1.dp` `line/soft` hairline borders, `38.dp` circular icon wells on transaction rows, geometric Canvas silhouettes (`Scanner`, `Cabinet`, `Folder`, `Note`, `Laptop`, `RemoteScreen`, `ServerRack`, `SparkOrbit`, `Shield`) rendered at low opacity in card corners, single unified header on Agent tab, 2-column Grid/List toggle on Keep, summary strip + filters on Tugas, grouped Settings.
  - **Klasik (v2):** Preserves the previous v2 visual layout (borderless cards, dot transaction rows, classic Ringkasan/Settings/Agent structure) switchable anytime in `Pengaturan → Kustomisasi → Gaya antarmuka` (git backup tag: `backup/ui-v2-before-siluet`).

## Dual-Mode Palette System & 2D Color Box
Every curated preset adapts automatically to both **Light** and **Dark** modes (and `Ikuti sistem`), maintaining WCAG AA (`≥ 4.5:1`) contrast for body ink, hero ink, and button labels (`onPrimary` / `onSecondary` derived via `pickAccessibleInk`).

### Default Tokens — Krem Elegan (Light) / Warm Charcoal (Dark)
| Token | Light Hex | Dark Hex | Role |
|---|---|---|---|
| `bg/cream` | `#F5EFE6` | `#171412` | Screen canvas ground |
| `bg/surface` | `#FFFFFF` | `#24201D` | Cards, sheets, bottom bar |
| `bg/sunken` | `#EFE8DD` | `#2F2925` | Tracks, neutral chips, icon wells |
| `bg/hero` | `#2E2925` | `#302A26` | Hero card, code blocks, user bubbles |
| `text/ink` | `#2A2522` | `#F5EFE6` | Primary text |
| `text/muted` | `#6E645B` | `#B0A498` | Secondary text (≥ 4.5:1) |
| `text/on-hero` | `#FFF8F0` | `#FFF8F0` | Primary text on hero |
| `text/on-hero-muted` | `#BBAEA1` | `#BFB3A7` | Secondary text on hero |
| `line/soft` | `#E8DFD2` | `#38312C` | Hairline borders & dividers |
| `orange/main` | `#E8743B` | `#EE7F47` | Active accent & primary data series |
| `orange/deep` | `#A6461A` | `#F3925E` | Links, active nav, high-contrast accent |
| `orange/tint` | `#FBE5D5` | `#3B261C` | Active indicator pills & icon wells |
| `status/ok` | `#557F61` | `#6FA37E` | Income, online health |
| `status/ok-tint` | `#E3EDE3` | `#1F3124` | Positive badge surface |
| `status/alert` | `#BF4128` | `#E8654C` | Over-limit & destructive warnings |

### 13 Curated Dual-Mode Combos (`ThemePreset.dualModePresets`)
- **Editorial (5):** Krem Elegan (`#E8743B`), Sage Kertas (`#3E7C59`), Kopi Amber (`#C67A2B`), Slate Kobalt (`#3B67B0`), Plum Senja (`#9E4A6B`).
- **Earthy (4):** Matcha Tenang (`#6B8A47`), Espresso (`#8F5B3C`), Gurun Pasir (`#B88933`), Bata Terakota (`#C45335`).
- **Modern (4):** Midnight Indigo (`#4F5BD5`), Graphite Mint (`#12997A`), Obsidian Crimson (`#C9384B`), Arctic Cyan (`#0E87A8`).

### 2D HSV Color Box (`ColorBoxPicker`)
- **Color Box (`aksen_bebas`):** Single-accent 2D Saturation × Value Canvas + Hue slider + 12 curated swatches + HEX input + live WCAG ratio pill. Automatically synthesizes tinted Light & Dark ground/surface/hero/deep palettes (`deriveAccentPalette`).
- **Kustom (`kustom`):** Manual 4-slot (`bg`, `surface`, `hero`, `accent`) editor with 2D Color Box dialog, live contrast warnings, and harmonious `Acak` generator.

## Typography
- **Display & Numbers:** Bricolage Grotesque (`Bold 36/40`, `SemiBold 22/28`, `SemiBold 18/24`).
- **UI Body & Labels:** Onest (`SemiBold 16/22`, `Medium 14/20`, `Regular 14/20`, `Medium 12/16`, `SemiBold 11/14`).

## Accessibility & Component Rules
- Minimum `48.dp` touch target for primary buttons, FABs, and interactive icon actions.
- Zero emojis as structural UI icons; use Material Outlined vector icons and geometric Canvas silhouettes.
- Never hardcode `Color.White` or `#FFF8F0` on `orangeMain` / `orangeDeep` containers; always bind `MaterialTheme.colorScheme.onSecondary` / `onPrimary`.
- Agent responses render native Compose Markdown (`AgentMarkdown`) with horizontal-scroll dark code blocks and one-tap clipboard Copy.
- Remote Desktop provides single-tap `Space` (`0x0020`, sticky-modifier compatible) in both Portrait keyboard row and Landscape floating pill.
