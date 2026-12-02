#!/usr/bin/env bash
# Baut ahsniper-<version>-26.3.jar gegen den ECHTEN Minecraft-26.3-Client (ab 26.x unverschleiert = lesbare Namen,
# daher kein Refmap / kein Remapping nötig). Braucht ein JDK 25 (JAVA_HOME oder javac im PATH) + curl + python3.
set -euo pipefail
cd "$(dirname "$0")"
MC=26.3
LOADER=0.20.1
MIXIN="0.17.5+mixin.0.8.7"
CACHE="${CACHE:-$HOME/.cache/ahsniper-build}"
JAVAC="${JAVA_HOME:+$JAVA_HOME/bin/}javac"
JAR="${JAVA_HOME:+$JAVA_HOME/bin/}jar"
VERSION=$(python3 -c "import json;print(json.load(open('res/fabric.mod.json'))['version'])")
mkdir -p "$CACHE/libs"

if [ ! -f "$CACHE/client-$MC.jar" ]; then
  echo "Lade Minecraft $MC Client + Bibliotheken …"
  python3 - "$MC" "$CACHE" <<'PY'
import json, os, sys, urllib.request
mc, cache = sys.argv[1], sys.argv[2]
man = json.load(urllib.request.urlopen("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"))
url = [v["url"] for v in man["versions"] if v["id"] == mc][0]
ver = json.load(urllib.request.urlopen(url))
for l in ver["libraries"]:
    a = l.get("downloads", {}).get("artifact")
    if not a or "natives" in a["path"]: continue
    fn = os.path.join(cache, "libs", os.path.basename(a["path"]))
    if not os.path.exists(fn): urllib.request.urlretrieve(a["url"], fn)
urllib.request.urlretrieve(ver["downloads"]["client"]["url"], os.path.join(cache, f"client-{mc}.jar"))
PY
fi
F="$CACHE/fabric-loader-$LOADER.jar"; [ -f "$F" ] || curl -sfL -o "$F" "https://maven.fabricmc.net/net/fabricmc/fabric-loader/$LOADER/fabric-loader-$LOADER.jar"
M="$CACHE/sponge-mixin-$MIXIN.jar";  [ -f "$M" ] || curl -sfL -o "$M" "https://maven.fabricmc.net/net/fabricmc/sponge-mixin/$MIXIN/sponge-mixin-$MIXIN.jar"

CP="$CACHE/client-$MC.jar:$(ls "$CACHE"/libs/*.jar | tr '\n' ':')$F:$M"
rm -rf build && mkdir -p build/classes dist
"$JAVAC" --release 21 -encoding UTF-8 -proc:none -Xlint:-options -cp "$CP" -d build/classes $(find src -name '*.java')
cp res/* build/classes/
OUT="dist/ahsniper-$VERSION-$MC.jar"
rm -f "$OUT"
"$JAR" --create --file "$OUT" -C build/classes .
echo "Fertig: $OUT"
