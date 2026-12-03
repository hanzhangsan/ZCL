# Clean-room log

Record every behavioral reference used while implementing. Do **not** paste or
translate source code from MojoLauncher/PojavLauncher/Amethyst.

| Date | Source | What was referenced | Independent implementation |
|---|---|---|---|
| 2026-11-28 | LWJGL 3.4.3 source / JavaDoc | SDL library loading and module list | build `libSDL3.so`, use upstream Java bindings |
| 2026-11-28 | SDL3 Android source/docs | SDLActivity owns SurfaceView; no CreateWindowFrom | GameActivity + SDLActivity glue, overlay in FrameLayout |
| 2026-11-28 | OpenJDK mobile docs | configure target and JVM variant | own build script under `runtime/` |
| 2026-11-28 | public 26.3 Android logs | SDL video driver/backend behavior | black-box reproduction, no code reuse |

## Rules

- Behavior reference is allowed; code copy/translation is not.
- If a file looks structurally identical to a reference project, flag it in review.
- Keep this log updated before merging runtime/window code.
