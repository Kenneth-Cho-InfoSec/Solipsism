#!/usr/bin/env bash
set -euo pipefail
# Capture-CC helper: cremona build invokes $CREMONA_CC with <out_exe> and <in.c>.
# We copy the lowered C11 file to $CREMONA_EMIT_OUT and touch a dummy exe.
OUT_EXE=""
IN_C=""
prev=""
for arg in "$@"; do
    if [ "$prev" = "-o" ]; then
        OUT_EXE="$arg"
    elif [[ "$arg" == *.c ]]; then
        IN_C="$arg"
    fi
    prev="$arg"
done
mkdir -p "$(dirname "$CREMONA_EMIT_OUT")"
cp "$IN_C" "$CREMONA_EMIT_OUT"
if [ -n "$OUT_EXE" ]; then
    printf '#!/bin/sh\nexit 0\n' > "$OUT_EXE"
    chmod +x "$OUT_EXE"
fi
