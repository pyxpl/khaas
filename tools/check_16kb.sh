#!/usr/bin/env bash
# Checks that every 64-bit native library in an APK is ready for 16 KB memory pages.
#   usage: tools/check_16kb.sh app.apk
# Libraries Khaas builds (libkhaas_*.so) must pass, or this exits with an error. Libraries from other projects
# (ONNX Runtime, the C++ runtime) are listed too, as warnings, so their state is never hidden but cannot be fixed here.
set -u
apk="${1:?usage: check_16kb.sh app.apk}"
work="$(mktemp -d)"; trap 'rm -rf "$work"' EXIT
unzip -q -o "$apk" 'lib/arm64-v8a/*.so' -d "$work" || { echo "no arm64 libraries in $apk"; exit 1; }
fail=0; warn=0
for so in "$work"/lib/arm64-v8a/*.so; do
  name="$(basename "$so")"
  # smallest alignment of the loadable segments, from the program headers
  align=0
  while read -r hex; do
    v=$((hex))
    if [ "$align" -eq 0 ] || [ "$v" -lt "$align" ]; then align=$v; fi
  done < <(readelf -lW "$so" | awk '$1 == "LOAD" { print $NF }')
  status="ok"
  [ "$align" -ge 16384 ] || status="NOT 16 KB ALIGNED (alignment $align)"
  case "$name" in
    libkhaas_*) kind="khaas" ;;
    *)          kind="third-party" ;;
  esac
  if [ "$status" = "ok" ]; then echo "ok    [$kind] $name"
  elif [ "$kind" = "khaas" ]; then echo "FAIL  [$kind] $name: $status"; fail=1
  else echo "WARN  [$kind] $name: $status"; warn=1; fi
done
# Uncompressed libraries must also start on a 16 KB boundary inside the APK (zipalign knows this as -P 16).
zipalign="$(find "${ANDROID_HOME:-/nonexistent}/build-tools" -name zipalign -type f 2>/dev/null | sort -V | tail -1)"
if [ -n "$zipalign" ]; then
  while read -r line; do
    case "$line" in
      *.so*BAD*) f="$(echo "$line" | grep -o '[^ /]*\.so')"
                 case "$f" in libkhaas_*) echo "FAIL  [khaas] $f: not 16 KB aligned inside the APK"; fail=1 ;;
                              *) echo "WARN  [third-party] $f: not 16 KB aligned inside the APK"; warn=1 ;; esac ;;
    esac
  done < <("$zipalign" -c -P 16 -v 4 "$apk" 2>&1)
else
  echo "WARN  zipalign not found: APK-level alignment not checked"; warn=1
fi
[ "$fail" -eq 0 ] || { echo "Khaas-built native libraries are not 16 KB ready."; exit 1; }
[ "$warn" -eq 0 ] && echo "All native libraries are 16 KB ready." || echo "Khaas libraries are 16 KB ready; see the warnings above for libraries from other projects."
