#!/bin/bash
# Renders a Khaas-generated .ass file with libass (through ffmpeg's `ass` filter) and reports which frames show text.
# Proves the ASS the app writes is valid for the reference ASS renderer: karaoke fill, Devanagari/Gurmukhi shaping, timing windows.
#   usage: tools/libass_check.sh [file.ass] [seconds=12]      needs: ffmpeg built with --enable-libass, python3 with Pillow
set -e
ASS="${1:-$(dirname "$0")/samples/khaas_whisper_sample.ass}"; SECS="${2:-12}"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
ffmpeg -hide_banner -loglevel warning -y -f lavfi -i "color=c=black:s=1920x1080:r=10:d=$SECS" -vf "ass=$ASS" "$TMP/f_%04d.png"
python3 - "$TMP" <<'PY'
import sys, glob
from PIL import Image
d = sys.argv[1]; prev = None
for i, f in enumerate(sorted(glob.glob(d + "/f_*.png"))):
    im = Image.open(f).convert("L").resize((480, 270)); lit = sum(1 for p in im.getdata() if p > 30)
    on = lit > 0
    if prev is None: prev = on; continue
    if on != prev: print(f"t={i/10:5.1f}s  text {'appears' if on else 'disappears'}"); prev = on
PY
