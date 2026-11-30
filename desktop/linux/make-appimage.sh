#!/bin/sh
# Builds Sonicwave-x86_64.AppImage from the app folder Gradle makes (gradle :desktop:createDistributable).
# Usage: desktop/linux/make-appimage.sh <path to appimagetool>
set -e
here=$(cd "$(dirname "$0")" && pwd)
app="$here/../build/compose/binaries/main/app/Sonicwave"
dir=$(mktemp -d)/Sonicwave.AppDir
mkdir -p "$dir/usr"
cp -r "$app/bin" "$app/lib" "$dir/usr/"
cat > "$dir/AppRun" <<'RUN'
#!/bin/sh
here=$(dirname "$(readlink -f "$0")")
exec "$here/usr/bin/Sonicwave" "$@"
RUN
chmod +x "$dir/AppRun"
cp "$here/../icons/jellywave.png" "$dir/io.github.dxtchman.Jellywave.png"
cp "$here/io.github.dxtchman.Jellywave.desktop" "$dir/"
sed -i 's/^Exec=.*/Exec=Sonicwave/' "$dir/io.github.dxtchman.Jellywave.desktop"
mkdir -p "$dir/usr/share/metainfo"
cp "$here/io.github.dxtchman.Jellywave.metainfo.xml" "$dir/usr/share/metainfo/io.github.dxtchman.Jellywave.appdata.xml"
ARCH=x86_64 APPIMAGE_EXTRACT_AND_RUN=1 "$1" "$dir" Sonicwave-x86_64.AppImage
