# Licensing / beta compliance

Status: reported (W0-H), 2026-11-28 — not legal advice

## Conclusion

- OpenJDK (GPLv2+CE): distributing the JRE requires the complete corresponding
  source (or a written offer) and the GPL text; modifications stay GPL. The
  Classpath Exception permits linking proprietary modules.
- LWJGL: BSD-3; keep notice and disclaimer.
- SDL3: Zlib; keep notice, mark modifications, do not misrepresent origin.
- Mesa: MIT, but component licenses vary; audit per file.
- OpenAL Soft: LGPL-2.x; provide notices and a relink path.
- Sodium: **PolyForm Shield 1.0.0**, not LGPL. Do not bundle/mirror; download
  at runtime from the official source, do not restrict replacement.
- Ore UI: Mojang `ore-ui` code is MIT, but Minecraft visual identity/fonts are
  not. Avoid trade-dress confusion.
- Biggest red flag: Mojang EULA may treat a custom client as a “Modded Version”
  or alteration. This needs legal review before any beta distribution.
- Beta: GDPR/PIPL may apply even to a small free test; provide privacy notice,
  deletion path, and explicit crash-log consent.

## Evidence

- https://www.gnu.org/licenses/old-licenses/gpl-2.0.html §3
- https://www.gnu.org/licenses/lgpl-3.0.html §4
- https://github.com/CaffeineMC/sodium/blob/dev/LICENSE.md
- https://www.minecraft.net/en-us/eula
- https://www.minecraft.net/en-us/usage-guidelines

## Gaps

- No lawyer review yet; EULA risk is unresolved.
