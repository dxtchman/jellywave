#!/bin/sh
# Builds Sonica-x86_64.AppImage from the app folder Gradle makes (gradle :desktop:createDistributable).
# Usage: desktop/linux/make-appimage.sh <path to appimagetool>
set -e
here=$(cd "$(dirname "$0")" && pwd)
app="$here/../build/compose/binaries/main/app/Sonica"
dir=$(mktemp -d)/Sonica.AppDir
mkdir -p "$dir/usr"
cp -r "$app/bin" "$app/lib" "$dir/usr/"
cat > "$dir/AppRun" <<'RUN'
#!/bin/sh
here=$(dirname "$(readlink -f "$0")")
exec "$here/usr/bin/Sonica" "$@"
RUN
chmod +x "$dir/AppRun"
cp "$here/../icons/sonica.png" "$dir/io.github.dxtchman.Sonica.png"
cp "$here/io.github.dxtchman.Sonica.desktop" "$dir/"
sed -i 's/^Exec=.*/Exec=Sonica/' "$dir/io.github.dxtchman.Sonica.desktop"
mkdir -p "$dir/usr/share/metainfo"
cp "$here/io.github.dxtchman.Sonica.metainfo.xml" "$dir/usr/share/metainfo/io.github.dxtchman.Sonica.appdata.xml"
ARCH=x86_64 APPIMAGE_EXTRACT_AND_RUN=1 "$1" "$dir" Sonica-x86_64.AppImage
