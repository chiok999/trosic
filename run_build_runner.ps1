# (Re)generate build_runner outputs for the app and its bundled local packages.
#
# The five Flutter packages below used to be git submodules; they are vendored as plain
# directories in this repo, so the package list is explicit instead of read from .gitmodules.

$ErrorActionPreference = 'Stop'

$mainProjectDir = Get-Location
$packages = @('custom_navigator', 'equalizer_flutter', 'external_path', 'move_to_background', 'scrobblenaut')

if (-not (Test-Path (Join-Path $mainProjectDir 'lib/.env'))) {
    Write-Error "lib/.env is missing. Copy lib/.env.example to lib/.env and fill in your API keys."
}

function Invoke-BuildRunner {
    param (
        [string]$dir,
        [string]$name
    )
    Write-Host "Processing $name at $dir" -ForegroundColor Cyan
    Set-Location $dir

    Write-Host "Running 'flutter pub get' for $name" -ForegroundColor Green
    flutter pub get

    Write-Host "Running 'dart run build_runner clean' for $name" -ForegroundColor Green
    dart run build_runner clean

    Write-Host "Running 'dart run build_runner build --delete-conflicting-outputs' for $name" -ForegroundColor Green
    dart run build_runner build --delete-conflicting-outputs
}

foreach ($packageDirName in $packages) {
    $packagePath = Join-Path -Path $mainProjectDir -ChildPath $packageDirName
    if (Test-Path $packagePath) {
        Invoke-BuildRunner $packagePath "package $packageDirName"
    }
    else {
        Write-Host "Package path $packagePath not found, skipping." -ForegroundColor Yellow
    }
}

# Clean and then run build_runner for the main project
Set-Location $mainProjectDir
Write-Host "Running 'flutter clean' for the main project before build" -ForegroundColor Yellow
flutter clean
# Run build_runner for the main project
Invoke-BuildRunner $mainProjectDir "main project"
