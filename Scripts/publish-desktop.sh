#!/usr/bin/env bash
# Build a self-contained Linux desktop demo without modifying an existing release.
set -euo pipefail

if (( $# < 2 || $# > 3 )) || [[ ! $2 =~ ^[0-9]{2}\.[0-9]{2}\.[0-9]{2}\.[1-9][0-9]*$ ]]; then
    echo "Usage: $0 (MiniCrm|MiniErp) YY.MM.DD.N [publish-root]" >&2
    exit 2
fi
app=$1
case "$app" in
    MiniCrm) database=mini-crm.db3 ;;
    MiniErp) database=mini-erp.db3 ;;
    *) echo "Unsupported desktop app $app" >&2; exit 2 ;;
esac
if [[ $(uname -sm) != "Linux x86_64" ]]; then
    echo "Run this script on Linux x64." >&2
    exit 1
fi
export JAVA_HOME=${JAVA_HOME:?Set JAVA_HOME to a Linux x64 JDK 25}
if [[ $("$JAVA_HOME/bin/jpackage" --version) != 25.* ]]; then
    echo "Use JDK 25." >&2
    exit 1
fi

version=$2
repo=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)
root=${3:-"$repo/../../Tripous.Seven.Java.Publish"}
parent=$(realpath -m -- "$root/$version/desktop/$app")
destination="$parent/linux-x64"
if [[ -e "$destination" || -L "$destination" ]]; then
    echo "Release already exists at $destination. Choose another version or publish root." >&2
    exit 1
fi
cd -- "$repo"
commit=$(git rev-parse HEAD)
status=$(git status --porcelain --untracked-files=normal)
dirty=false
if [[ -n $status ]]; then dirty=true; fi
mkdir -p -- "$parent"
stage=$(mktemp -d "$parent/.linux-x64.XXXXXXXX")
trap 'rm -r -- "$stage"' EXIT
mkdir "$stage/mods" "$stage/artifacts"

artifact="${app,,}-app"
module="${app,,}.app"
target="Samples/$app/$app.App/target"
mvn -B -pl ":$artifact" -am '-P!development' -DskipTests clean package \
    org.apache.maven.plugins:maven-dependency-plugin:3.7.0:build-classpath \
    -DincludeScope=runtime -Dmdep.outputFile=target/desktop-runtime.cp

# Use the platform JavaFX modules and only the database driver used by DesktopDemo.
IFS=: read -r -a dependencies <<< "$(cat "$target/desktop-runtime.cp")"
for jar in "${dependencies[@]}"; do
    case "${jar##*/}" in
        tripous-*|samples-shared-*|"${app,,}"-*|jackson-*|sqlite-jdbc-*|javafx-*-linux.jar|jfx-*-linux.jar)
            cp -- "$jar" "$stage/mods/" ;;
    esac
done
cp -- "$target/$artifact-"*.jar "$stage/mods/"
"$JAVA_HOME/bin/java" --module-path "$stage/mods" --describe-module "$module"

# Keep JavaFX and SQLite in modular JARs so their native libraries remain available.
"$JAVA_HOME/bin/jlink" --output "$stage/runtime" \
    --add-modules java.se,jdk.unsupported,jdk.crypto.ec,jdk.localedata,jdk.charsets,jdk.zipfs \
    --strip-debug --no-header-files --no-man-pages --strip-native-commands
"$JAVA_HOME/bin/jpackage" --type app-image --dest "$stage/artifacts" \
    --name "$app.App" --app-version "$version" --runtime-image "$stage/runtime" \
    --module-path "$stage/mods" --module "$module/$module.Program" \
    --java-options '--enable-native-access=javafx.graphics,org.xerial.sqlitejdbc'

image="$stage/artifacts/$app.App"
test -x "$image/bin/$app.App"
unzip -p "$image"/lib/app/mods/tripous-desktop-fx-*.jar tripous/desktop/fx/Tripous.jpg | cmp - Tripous.jpg
cp LICENSE "$image/"
sed -e "s/@APP@/$app/g" -e "s/@DATABASE@/$database/g" \
    Samples/Shared/DesktopReleaseReadMe.md > "$image/README.md"
echo '{"DesktopDemo":{"Enabled":true}}' > "$image/bin/desktop-demo.json"
(
    cd "$stage/artifacts"
    archive="$app-$version-linux-x64.tar.gz"
    tar -czf "$archive" "$app.App"
    cat > manifest.json <<JSON
{
  "application": "$app",
  "version": "$version",
  "gitCommit": "$commit",
  "checkoutDirty": $dirty,
  "configuration": "Release",
  "selfContained": true,
  "packages": ["$archive"]
}
JSON
    sha256sum -- "$archive" manifest.json > SHA256SUMS
    sha256sum -c SHA256SUMS
)
mv -T --no-clobber -- "$stage/artifacts" "$destination"
if [[ -d "$stage/artifacts" ]]; then
    echo "Another publish created $destination." >&2
    exit 1
fi
echo "$app $version published locally to $destination"
