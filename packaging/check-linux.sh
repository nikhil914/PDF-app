#!/usr/bin/env bash
# Installs the built package and opens PDFs with the installed app.
set -euo pipefail
cd "$(dirname "$0")/.."
out=$PWD/build/check
sample=core/pdf-engine/src/jvmTest/resources/sample.pdf
mkdir -p "$out"
# Every desktop has this folder, build machines do not, and the package registers its menu entry there.
sudo mkdir -p /usr/share/desktop-directories
sudo apt-get install -y -q xvfb xdotool imagemagick ./composeApp/build/compose/binaries/main/deb/*.deb >"$out/install.log" 2>&1 ||
    { tail -30 "$out/install.log"; exit 1; }
cp "$sample" "$out/First file.pdf"
cp "$sample" "$out/Second file.pdf"
app=$(dpkg -L pdf-app | grep '/bin/' | head -1)

export DISPLAY=:97
Xvfb "$DISPLAY" -screen 0 1400x1000x24 &
screen=$!
trap 'kill $screen' EXIT
sleep 2

wait_title() {
    for _ in $(seq 60); do
        if xdotool search --name "^$1$" >/dev/null 2>&1; then return; fi
        sleep 1
    done
    import -window root "$out/failed.png"
    echo "No window named '$1'" >&2
    exit 1
}

"$app" "$out/First file.pdf" &
wait_title 'First file.pdf - PDF App'
sleep 3
import -window root "$out/first.png"
timeout 30 "$app" "$out/Second file.pdf"
wait_title 'Second file.pdf - PDF App'
sleep 3
import -window root "$out/second.png"
entry=$(grep -rsl --include='*pdf-app*.desktop' 'application/pdf' /usr/share/applications /usr/local/share/applications || true)
[ -n "$entry" ] || { echo 'No menu entry offers to open PDFs' >&2; dpkg -L pdf-app | grep desktop >&2; tail -20 "$out/install.log" >&2; exit 1; }
echo "$entry"
echo 'Installed and opened two files in one window.'
