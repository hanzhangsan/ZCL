#!/usr/bin/env bash
set -euo pipefail

apk=${1:?APK path is required}
case ${2:-signed} in
  signed)
    "$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --verbose "$apk"
    "$ANDROID_HOME/build-tools/35.0.0/zipalign" -c -P 16 4 "$apk"
    ;;
  unsigned) ;; # The protected job aligns and verifies the final signature.
  *) echo "Expected signed or unsigned verification mode" >&2; exit 2 ;;
esac
python3 - "$apk" <<'PY'
import sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as apk:
    names = set(apk.namelist())
    required = [
        "assets/game-bridge.jar", "assets/zcl-input-agent.jar",
        "assets/zcl-input-hooks.jar", "assets/jre25.zip",
    ] + ["lib/arm64-v8a/" + x for x in (
        "libjvm.so", "libSDL3.so", "libzclgamehost.so",
        "libfreetype.so", "libshaderc.so", "libspirv-cross.so",
        "liblwjgl.so", "liblwjgl_vma.so", "liblwjgl_stb.so", "libjemalloc.so",
        "libopenal.so",
    )]
    missing = [p for p in required if p not in names]
    if missing:
        sys.exit("Do not publish: runtime components missing: " + ", ".join(missing))
    with zipfile.ZipFile(apk.open("assets/jre25.zip")) as jre:
        for entry in ("lib/modules", "lib/server/libjvm.so", "lib/security/cacerts"):
            assert jre.getinfo(entry).file_size > 0, entry
PY

unzip -tq "$apk"
native=$(mktemp -d)
trap 'rm -rf -- "$native"' EXIT
unzip -q "$apk" 'lib/arm64-v8a/*.so' -d "$native"
for so in "$native"/lib/arm64-v8a/*.so; do
  readelf -h "$so" | grep -Eq 'Machine:[[:space:]]+AArch64'
  alignments=$(readelf -Wl "$so" | awk '$1 == "LOAD" { print $NF }')
  test -n "$alignments"
  for alignment in $alignments; do
    if (( alignment < 16384 )); then echo "Bad ELF alignment: $so ($alignment)" >&2; exit 1; fi
  done
done

# Log the APK digest separately from the upload-artifact ZIP digest.
sha256sum "$apk"
