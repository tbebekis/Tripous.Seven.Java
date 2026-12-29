# Build the two release images locally on Windows and return the ZIPs to the kit.
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
Add-Type -AssemblyName System.IO.Compression.FileSystem
$version = (Get-Content "$PSScriptRoot/version.txt" -Raw).Trim()
$commit = (Get-Content "$PSScriptRoot/commit.txt" -Raw).Trim()
if ($version -notmatch '^\d{2}\.\d{2}\.\d{2}\.[1-9]\d*$' -or $commit -notmatch '^[a-f0-9]{40}$') {
    throw 'Invalid release metadata.'
}
$output = Join-Path $PSScriptRoot 'output'
if (Test-Path $output) { throw 'Move the previous output folder before rebuilding.' }

function Get-ChecksumLine($File) {
    $hash = (Get-FileHash -LiteralPath $File -Algorithm SHA256).Hash.ToLowerInvariant()
    return "$hash  $([IO.Path]::GetFileName($File))"
}

function Assert-DesktopLogo($Image) {
    $jars = @(Get-ChildItem -LiteralPath "$Image/app/mods" -Filter 'tripous-desktop-fx-*.jar' -File)
    if ($jars.Count -ne 1) { throw "Expected one desktop JAR in $Image." }
    $jar = [IO.Compression.ZipFile]::OpenRead($jars[0].FullName)
    try {
        $entry = $jar.GetEntry('tripous/desktop/fx/Tripous.jpg')
        if (!$entry -or !$entry.Length) { throw "Missing or empty Tripous.jpg in $Image." }
        $stream = $entry.Open()
        try {
            $actual = (Get-FileHash -InputStream $stream -Algorithm SHA256).Hash
            $expected = (Get-FileHash -LiteralPath "$work/src/Tripous.jpg" -Algorithm SHA256).Hash
            if ($actual -ne $expected) { throw "Incorrect Tripous.jpg in $Image." }
        } finally { $stream.Dispose() }
    } finally { $jar.Dispose() }
}

function Publish-Image($App, $Database) {
    $name = $App.ToLowerInvariant()
    $module = "$name.app"
    $target = "$work/src/Samples/$App/$App.App/target"
    $mods = "$work/$App-mods"
    New-Item -ItemType Directory -Path $mods | Out-Null
    $classpath = (Get-Content "$target/desktop-runtime.cp" -Raw).Trim()
    foreach ($jar in $classpath.Split([IO.Path]::PathSeparator)) {
        $leaf = [IO.Path]::GetFileName($jar)
        if ($leaf -match "^(tripous-|samples-shared-|$name-|jackson-|sqlite-jdbc-)" -or
            $leaf -match '^(javafx-|jfx-).*-win\.jar$') {
            Copy-Item -LiteralPath $jar -Destination $mods
        }
    }
    Copy-Item "$target/$name-app-*.jar" $mods
    if (!(Test-Path "$mods/javafx-graphics-*-win.jar")) { throw 'Missing Windows JavaFX modules.' }
    & "$env:JAVA_HOME/bin/jpackage.exe" --type app-image --dest "$work/images" `
        --name "$App.App" --app-version $version --runtime-image "$work/runtime" `
        --module-path $mods --module "$module/$module.Program" `
        --java-options '--enable-native-access=javafx.graphics,org.xerial.sqlitejdbc'
    if ($LASTEXITCODE) { throw "jpackage failed for $App." }

    $image = "$work/images/$App.App"
    foreach ($file in @("$App.App.exe", 'runtime/bin/server/jvm.dll', 'app/mods')) {
        if (!(Test-Path "$image/$file")) { throw "Missing $file in $App." }
    }
    Assert-DesktopLogo $image
    Copy-Item "$work/src/LICENSE" $image
    '{"DesktopDemo":{"Enabled":true}}' | Set-Content "$image/desktop-demo.json" -Encoding ASCII
    @"
# $App desktop demo for Windows x64

Extract the entire ZIP to a local folder and open $App.App.exe inside $App.App.
Keep desktop-demo.json beside the launcher. Java, JavaFX and SQLite are included.

Sign in with admin and the initial demo password tripous. Change it under
General > Change Password. Use sample data only. This account has full access.

Your database is %APPDATA%\Tripous.$App.Java.Demo\$Database.
Close the application before backing up that folder. Extract updates into a new
folder. The application keeps your existing records, settings and password.
"@ | Set-Content "$image/README.md" -Encoding ASCII

    $dest = "$work/output/$App/win-x64"
    New-Item -ItemType Directory -Path $dest -Force | Out-Null
    $archive = "$App-$version-win-x64.zip"
    [IO.Compression.ZipFile]::CreateFromDirectory($image, "$dest/$archive",
        [IO.Compression.CompressionLevel]::Optimal, $true)
    [ordered]@{
        application = $App
        version = $version
        gitCommit = $commit
        checkoutDirty = $false
        configuration = 'Release'
        selfContained = $true
        packages = @($archive)
    } | ConvertTo-Json | Set-Content "$dest/manifest.json" -Encoding ASCII
    @(
        Get-ChecksumLine "$dest/$archive"
        Get-ChecksumLine "$dest/manifest.json"
    ) | Set-Content "$dest/SHA256SUMS" -Encoding ASCII
    Write-Output "Created $archive"
}

$work = Join-Path ([IO.Path]::GetTempPath()) ([IO.Path]::GetRandomFileName())
New-Item -ItemType Directory -Path $work | Out-Null
Push-Location $work
try {
    $checksums = Get-Content "$PSScriptRoot/SHA256SUMS"
    foreach ($item in @('jdk','maven','repo','source')) {
        Write-Output "Checking and extracting $item"
        $zip = "$PSScriptRoot/$item.zip"
        if ($checksums -notcontains (Get-ChecksumLine $zip)) { throw "Invalid $item archive." }
        $folder = $work
        if ($item -eq 'repo') { $folder = "$work/repo" }
        if ($item -eq 'source') { $folder = "$work/src" }
        [IO.Compression.ZipFile]::ExtractToDirectory($zip, $folder)
    }
    $env:JAVA_HOME = Join-Path $work 'jdk-25.0.5.1+2'
    $env:Path = "$env:JAVA_HOME\bin;$env:Path"
    Set-Location "$work/src"
    & "$work/apache-maven-3.9.16/bin/mvn.cmd" -o -B -ntp "-Dmaven.repo.local=$work/repo" `
        '-Djavafx.platform=win' -pl ':minicrm-app,:minierp-app' -am '-P!development' `
        '-Dmaven.test.skip=true' clean package `
        'org.apache.maven.plugins:maven-dependency-plugin:3.7.0:build-classpath' `
        '-DincludeScope=runtime' '-Dmdep.outputFile=target/desktop-runtime.cp'
    if ($LASTEXITCODE) { throw 'Maven build failed.' }
    & "$env:JAVA_HOME/bin/jlink.exe" --output "$work/runtime" `
        --add-modules 'java.se,jdk.unsupported,jdk.crypto.ec,jdk.localedata,jdk.charsets,jdk.zipfs' `
        --strip-debug --no-header-files --no-man-pages --strip-native-commands
    if ($LASTEXITCODE) { throw 'jlink failed.' }
    Publish-Image MiniCrm mini-crm.db3
    Publish-Image MiniErp mini-erp.db3
    Copy-Item "$work/output" $output -Recurse
    foreach ($app in @('MiniCrm','MiniErp')) {
        $dest = "$output/$app/win-x64"
        $expected = Get-Content "$work/output/$app/win-x64/SHA256SUMS"
        foreach ($file in @("$app-$version-win-x64.zip", 'manifest.json')) {
            if ($expected -notcontains (Get-ChecksumLine "$dest/$file")) { throw "Copy failed for $file." }
        }
    }
    Write-Output "Verified both Windows packages in $output"
} finally {
    Pop-Location
    Remove-Item -LiteralPath $work -Recurse -Force
}
