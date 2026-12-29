#!/usr/bin/env bash
# Prepare an offline Windows build kit from the committed sources.
set -euo pipefail

if (( $# != 2 )) || [[ ! $1 =~ ^[0-9]{2}\.[0-9]{2}\.[0-9]{2}\.[1-9][0-9]*$ ]]; then
    echo "Usage: $0 YY.MM.DD.N new-kit-directory" >&2
    exit 2
fi
version=$1
kit=$(realpath -m -- "$2")
if [[ -e "$kit" || -L "$kit" ]]; then
    echo "Choose a new kit directory." >&2
    exit 1
fi
cd "$(dirname -- "${BASH_SOURCE[0]}")/.."
commit=$(git rev-parse HEAD)
work=$(mktemp -d)
trap 'rm -r -- "$work"' EXIT
mkdir "$work/kit" "$work/src"
git archive --format=zip -o "$work/kit/source.zip" "$commit" -- LICENSE Tripous.jpg pom.xml '*/pom.xml' \
    'tripous*/src/main/*' 'Samples/Shared/src/main/*' 'Samples/Mini*/Mini*.App/src/main/*' \
    'Samples/Mini*/Mini*.App/src/release/*' 'Samples/Mini*/Mini*.Desktop/src/main/*' \
    'Samples/Mini*/Mini*.Lib/src/main/*' 'Samples/MiniErp/MiniErp.Lib/src/release/*' \
    'Samples/MiniErp/MiniErp.Common/src/main/*'
cp Scripts/publish-desktop.ps1 "$work/kit/"
sed 's/\r*$//;s/$/\r/' Scripts/BuildDesktopDemos.cmd > "$work/kit/BuildDesktopDemos.cmd"
cd "$work"
printf '%s\n' "$commit" > kit/commit.txt
printf '%s\n' "$version" > kit/version.txt
curl -fsSL --retry 3 -o kit/jdk.zip \
    'https://github.com/adoptium/temurin25-binaries/releases/download/jdk-25.0.5.1%2B2/OpenJDK25U-jdk_x64_windows_hotspot_25.0.5.1_2.zip'
echo '849d380ab0a64d9098e7d3a2de28beb73841c3b255c8284f019ccd8748c5eb5b  kit/jdk.zip' | sha256sum -c -
curl -fsSL --retry 3 -o kit/maven.zip \
    'https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.16/apache-maven-3.9.16-bin.zip'
echo 'ed41650d42485cfc243fad22158caf9cbb5dc408ce7a09ddb94dd42a019de929ca43065bfa450612cf12bf78b5cafa3884b96c090de326ff590448c933454af3  kit/maven.zip' | sha512sum -c -
unzip -q kit/maven.zip
unzip -q kit/source.zip -d src
test -s src/Tripous.jpg || { echo "Missing Tripous.jpg in source.zip" >&2; exit 1; }

# Populate an isolated Maven repository, including platform-specific JavaFX JARs.
cd src
"$work/apache-maven-3.9.16/bin/mvn" -B -ntp "-Dmaven.repo.local=$work/repo" \
    -Djavafx.platform=win -pl :minicrm-app,:minierp-app -am '-P!development' \
    -Dmaven.test.skip=true clean package \
    org.apache.maven.plugins:maven-dependency-plugin:3.7.0:build-classpath \
    -DincludeScope=runtime -Dmdep.outputFile=target/desktop-runtime.cp
unzip -p tripous-desktop-fx/target/tripous-desktop-fx-*.jar tripous/desktop/fx/Tripous.jpg | cmp - Tripous.jpg
cd "$work/repo"
zip -qr "$work/kit/repo.zip" .
cd "$work/kit"
sha256sum *.zip > SHA256SUMS
mkdir -p "$(dirname "$kit")"
mv -T -n "$work/kit" "$kit"
test ! -d "$work/kit"
echo "Prepared $kit for Windows x64"
