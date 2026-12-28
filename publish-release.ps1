param(
    [string]$Message = "",
    [string]$Notes = "",
    [switch]$SkipBuild
)

$ErrorActionPreference = "Stop"

# Resolve GitHub CLI (gh)
$ghCmd = Get-Command gh -ErrorAction SilentlyContinue
$ghExe = if ($ghCmd) { $ghCmd.Source } elseif (Test-Path "C:\Program Files\GitHub CLI\gh.exe") { "C:\Program Files\GitHub CLI\gh.exe" } else { $null }
if (-not $ghExe) {
    throw "GitHub CLI (gh) wurde nicht gefunden. Installiere sie z.B. mit: winget install --id GitHub.cli -e"
}

# Read mod_version from mod/gradle.properties (single source of truth)
$propsPath = Join-Path $PSScriptRoot "mod\gradle.properties"
$versionLine = Get-Content $propsPath | Where-Object { $_ -match "^\s*mod_version\s*=" } | Select-Object -First 1
if (-not $versionLine) {
    throw "mod_version nicht in $propsPath gefunden."
}
$version = ($versionLine -split "=", 2)[1].Trim()
$tag = "v$version"
$jarPath = Join-Path $PSScriptRoot "mod\build\libs\squadsync-$version.jar"

Write-Host "=== SquadSync Release $tag ==="

# 1. Build Mod JAR
if (-not $SkipBuild) {
    Write-Host "[1/4] Baue squadsync-$version.jar..."
    Push-Location (Join-Path $PSScriptRoot "mod")
    try {
        .\gradlew.bat build --no-daemon
        if ($LASTEXITCODE -ne 0) { throw "Gradle-Build fehlgeschlagen." }
    } finally {
        Pop-Location
    }
}
if (-not (Test-Path $jarPath)) {
    throw "Fertige JAR nicht gefunden: $jarPath"
}

# 2. Check GitHub Auth
Write-Host "[2/4] Pruefe GitHub-Login..."
& $ghExe auth status | Out-Null
if ($LASTEXITCODE -ne 0) {
    throw "Du bist nicht bei GitHub CLI angemeldet. Bitte fuehre 'gh auth login' aus."
}

# 3. Commit & Push to main
Write-Host "[3/4] Committe & pushe auf origin/main..."
$status = git status --porcelain
if ($status) {
    git add -A
    $commitMsg = if ($Message) { $Message } else { "Release $tag" }
    git commit -m $commitMsg
    if ($LASTEXITCODE -ne 0) { throw "git commit fehlgeschlagen." }
}
git push -u origin main
if ($LASTEXITCODE -ne 0) { throw "git push fehlgeschlagen." }

# 4. Create or update GitHub Release with JAR asset
Write-Host "[4/4] Erstelle GitHub-Release $tag mit Asset..."
$prevEap = $ErrorActionPreference
$ErrorActionPreference = "Continue"
& $ghExe release view $tag 1>$null 2>$null
$releaseExists = ($LASTEXITCODE -eq 0)
$ErrorActionPreference = $prevEap

if ($releaseExists) {
    & $ghExe release upload $tag $jarPath --clobber
    if ($LASTEXITCODE -ne 0) { throw "Asset-Upload fehlgeschlagen." }
} else {
    $releaseNotes = if ($Notes) { $Notes } else { "SquadSync Release $tag`n`nInstallation: Einfach ``squadsync-$version.jar`` in deinen Forge-1.8.9-``mods``-Ordner legen." }
    & $ghExe release create $tag $jarPath --title "SquadSync $tag" --notes $releaseNotes
    if ($LASTEXITCODE -ne 0) { throw "Release-Erstellung fehlgeschlagen." }
}

$releaseUrl = & $ghExe release view $tag --json url --jq ".url"
Write-Host ""
Write-Host "FERTIG! Release verfuegbar unter: $releaseUrl"
