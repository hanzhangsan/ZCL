# SDL3 Java glue

These files are vendored from SDL **3.4.20**
(`android-project/app/src/main/java/org/libsdl/app/`) under the **Zlib**
license. They are upstream glue, not clean-room code.

Source: https://github.com/libsdl-org/SDL/tree/release-3.4.20/android-project

The files are kept unmodified except for this notice. `SDLActivity` owns the
Android SurfaceView and lifecycle; our `GameActivity` will extend it.

See `SDL/LICENSE.txt` in the build tree and the `NOTICE` in the app's about
screen before beta distribution.
