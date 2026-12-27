param(
    [string]$Repo = "gcfrxbots/clairvoyance",
    [string]$Branch = "dev",
    [string]$AndroidNotes = "Clairvoyance Android release",
    [string]$PebbleNotes = "Clairvoyance watchapp release"
)

$ErrorActionPreference = "Stop"

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$releasesDir = Join-Path $repoRoot "Releases"
if (-not (Test-Path $releasesDir)) {
    New-Item -ItemType Directory -Path $releasesDir -Force | Out-Null
}

$apkSource = Join-Path $repoRoot "android\app\build\outputs\apk\release\app-release.apk"
$pbwCandidates = Get-ChildItem -Path (Join-Path $repoRoot "pebble\build") -Filter "*.pbw" -ErrorAction SilentlyContinue | Sort-Object LastWriteTime -Descending
$pbwSource = if ($pbwCandidates) { $pbwCandidates[0].FullName } else { "" }

$gradlePath = Join-Path $repoRoot "android\app\build.gradle.kts"
$pkgPath = Join-Path $repoRoot "pebble\package.json"

$apkDest = Join-Path $releasesDir "clairvoyance.apk"
$pbwDest = Join-Path $releasesDir "clairvoyance.pbw"

if (Test-Path $apkSource) { Copy-Item -Path $apkSource -Destination $apkDest -Force }
if ($pbwSource -and (Test-Path $pbwSource)) { Copy-Item -Path $pbwSource -Destination $pbwDest -Force }

function Get-GradleVersion([string]$path) {
    $text = Get-Content -Path $path -Raw
    $vc = [int]([regex]::Match($text, 'versionCode\s*=\s*(\d+)').Groups[1].Value)
    $vn = [regex]::Match($text, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
    return @{ versionCode = $vc; versionName = $vn }
}

function Get-ArtifactMeta([string]$filePath, [string]$fileName) {
    $hash = (Get-FileHash -Algorithm SHA256 -Path $filePath).Hash.ToLowerInvariant()
    $size = (Get-Item -Path $filePath).Length
    $url = "https://raw.githubusercontent.com/$Repo/$Branch/Releases/$fileName"
    return @{
        sha256 = $hash
        sizeBytes = $size
        downloadUrl = $url
    }
}

$cvVer = Get-GradleVersion $gradlePath
$cvPkg = Get-Content -Path $pkgPath -Raw | ConvertFrom-Json

$apkMeta = Get-ArtifactMeta -filePath $apkDest -fileName "clairvoyance.apk"
$pbwMeta = Get-ArtifactMeta -filePath $pbwDest -fileName "clairvoyance.pbw"

$manifest = [ordered]@{
    schemaVersion = 1
    repo = $Repo
    branch = $Branch
    updatedAtUtc = [DateTime]::UtcNow.ToString("yyyy-MM-ddTHH:mm:ssZ")
    companionApps = @(
        [ordered]@{
            id = "clairvoyance_android"
            name = "Clairvoyance"
            packageName = "com.rxdev.clairvoyance"
            versionCode = $cvVer.versionCode
            versionName = $cvVer.versionName
            file = "clairvoyance.apk"
            downloadUrl = $apkMeta.downloadUrl
            sha256 = $apkMeta.sha256
            sizeBytes = $apkMeta.sizeBytes
            notes = $AndroidNotes
        }
    )
    watchapps = @(
        [ordered]@{
            id = "clairvoyance"
            name = [string]$cvPkg.pebble.displayName
            watchappUuid = [string]$cvPkg.pebble.uuid
            version = [string]$cvPkg.version
            platforms = @($cvPkg.pebble.targetPlatforms)
            file = "clairvoyance.pbw"
            downloadUrl = $pbwMeta.downloadUrl
            sha256 = $pbwMeta.sha256
            sizeBytes = $pbwMeta.sizeBytes
            notes = $PebbleNotes
        }
    )
}

$manifestJson = ($manifest | ConvertTo-Json -Depth 6) + "`n"
$manifestPath = Join-Path $releasesDir "manifest.json"
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllText($manifestPath, $manifestJson, $utf8NoBom)

Write-Host "Staged Clairvoyance releases in $releasesDir ($Branch)"
Write-Host "  clairvoyance.apk v$($cvVer.versionName) ($($cvVer.versionCode)) sha256=$($apkMeta.sha256)"
Write-Host "  clairvoyance.pbw v$($cvPkg.version) sha256=$($pbwMeta.sha256)"
