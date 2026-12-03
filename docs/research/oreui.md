# Ore UI visual language and legal boundary

Status: reported (W0-G), 2026-11-28

## Conclusion

- Visual language (community reverse-engineering): 0 radius, 2 px hard border,
  hard bevel; panel `#313233`, title `#48494A`, outline `#1E1E1F`, highlight
  `#5A5B5C`, shadow `#333334`.
- Button green `#3C8527`, pressed `#1D4D13`; accents `#6CC349`, `#8CB3FF`,
  `#FFE866`, `#F46D6D`; 40 px button height; press sinks 4 px / 0.1 s.
- Toggle 58×24, slider head 28 px, track 8 px, checkbox 20 px; modal title bar
  40 px; scrim `rgba(0,0,0,.7)`.
- Fonts: Minecraft Ten/Five/Seven are proprietary. Use OFL alternatives:
  Silkscreen / Press Start 2P for Latin, Fusion Pixel / Ark Pixel for CJK,
  Noto Sans SC / Inter for body.
- Legal: style/layout can be referenced; assets, fonts, logo, sounds,
  screenshots, Ore UI runtime and internal code cannot be copied. Do not call
  the product “Ore UI”; mark “NOT AN OFFICIAL MINECRAFT PRODUCT”.

## Evidence

- https://minecraft.wiki/w/Ore_UI
- https://github.com/Mojang/ore-ui (code MIT; visual identity not included)
- https://minecraft.net/en-us/usage-guidelines
- https://github.com/TakWolf/fusion-pixel-font

## Gaps

- Official Ore UI tokens are not public; colors/sizes are community-derived.
