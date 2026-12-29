#!/usr/bin/env bash
# Create a private localhost certificate and a separate client truststore.
set -euo pipefail
umask 077

dir="$HOME/.config/tripous/minierp-java-tls"
if [[ -e "$dir" || -L "$dir" ]]; then
    echo "Refusing to overwrite $dir. Move it aside before renewing the certificate." >&2
    exit 1
fi

keytool="${JAVA_HOME:+$JAVA_HOME/bin/}keytool"
mkdir -p "$(dirname "$dir")"
temp=$(mktemp -d "$dir.XXXXXXXX")
trap 'find "$temp" -depth -delete' EXIT
openssl rand -hex 32 > "$temp/server.pass"
openssl rand -hex 32 > "$temp/client.pass"
"$keytool" -genkeypair -alias localhost -keyalg RSA -keysize 3072 -validity 365 \
    -dname "CN=localhost" -ext "SAN=DNS:localhost,IP:127.0.0.1" -ext EKU=serverAuth \
    -storetype PKCS12 -keystore "$temp/server.p12" -storepass:file "$temp/server.pass"
"$keytool" -exportcert -alias localhost -rfc -file "$temp/localhost.pem" \
    -keystore "$temp/server.p12" -storepass:file "$temp/server.pass"
"$keytool" -importcert -noprompt -alias localhost -file "$temp/localhost.pem" \
    -storetype PKCS12 -keystore "$temp/client.p12" -storepass:file "$temp/client.pass"
printf 'server.ssl.key-store-password=%s\n' "$(<"$temp/server.pass")" > "$temp/server.properties"
unlink "$temp/server.pass"
mkdir "$dir"
mv "$temp"/* "$dir/"
echo "Development HTTPS files created in $dir"
