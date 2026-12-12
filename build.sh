#!/bin/sh
# Usage: ./build.sh path/to/Mindustry.jar   (needs a JDK; dalvik-exchange or dx adds Android support)
set -e
rm -rf build && mkdir -p build/classes
javac --release 8 -nowarn -classpath "$1" -d build/classes src/pollution/*.java
cp mod.hjson build/classes/
[ -f icon.png ] && cp icon.png build/classes/ || true
(cd build/classes && jar cf ../Pollution-desktop.jar .)
DX=$(command -v dalvik-exchange || command -v dx || true)
if [ -n "$DX" ]; then
    "$DX" --dex --min-sdk-version=26 --output=build/classes.dex build/Pollution-desktop.jar
    cp build/Pollution-desktop.jar build/Pollution.jar
    (cd build && jar uf Pollution.jar classes.dex)
fi
