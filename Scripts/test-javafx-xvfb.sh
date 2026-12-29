#!/usr/bin/env bash
# Run the JavaFX tests in a private Linux desktop with window focus management.
set -euo pipefail
cd "$(dirname "$0")/.."
for tool in xvfb-run Xvfb xauth xprop dbus-run-session metacity mvn; do
    command -v "$tool" >/dev/null || { echo "Missing command: $tool" >&2; exit 1; }
done

export GSETTINGS_BACKEND=memory GIO_USE_VFS=local
xvfb-run -a -s "-screen 0 1920x1080x24 -nolisten tcp" dbus-run-session -- bash -euc '
    metacity --sm-disable --compositor=none &
    wm=$!
    trap "kill $wm 2>/dev/null || true" EXIT
    until xprop -root _NET_SUPPORTING_WM_CHECK | grep -Eq "0x[1-9a-fA-F]"; do
        if ! kill -0 "$wm" 2>/dev/null || (( SECONDS >= 10 )); then
            echo "Metacity did not acquire the Xvfb display." >&2
            exit 1
        fi
    done
    mvn -Pjavafx-integration -pl :tripous-desktop-tests -am "$@" verify
' bash "$@"
