#!/usr/bin/env bash
# Sync this project to deskwin, build the APK there with Android Studio's
# toolchain (JBR + SDK), and copy it back to ./hourly-dual.apk.
#   ./build_on_deskwin.sh            release APK (debug-signed, fast)
#   ./build_on_deskwin.sh clean      clean first
set -euo pipefail
cd "$(dirname "$0")"
REMOTE='AndroidStudioProjects/hourly-dual'
LAB='AndroidStudioProjects/labmon'

ssh -o LogLevel=ERROR deskwin "if not exist ${REMOTE//\//\\} mkdir ${REMOTE//\//\\}"
tar -cf - --exclude=build --exclude=.gradle --exclude=.kotlin --exclude=local.properties \
    --exclude=hourly-dual.apk --exclude=gradlew --exclude=gradlew.bat --exclude=gradle-wrapper.jar \
    --exclude=.idea . | ssh -o LogLevel=ERROR deskwin "tar -xf - -C $REMOTE"

tasks="assembleRelease"
[[ "${1:-}" == clean ]] && tasks="clean assembleRelease"
ps=$(mktemp --suffix=.ps1)
trap 'rm -f "$ps"' EXIT
cat > "$ps" <<PS
\$ErrorActionPreference = 'Stop'
\$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
if (-not \$env:ANDROID_HOME) { \$env:ANDROID_HOME = Join-Path \$env:LOCALAPPDATA 'Android\Sdk' }
\$root = Join-Path \$env:USERPROFILE '${REMOTE//\//\\}'
\$lab = Join-Path \$env:USERPROFILE '${LAB//\//\\}'
Set-Location \$root
if (-not (Test-Path .\gradlew.bat)) {
  Copy-Item (Join-Path \$lab 'gradlew.bat') .\gradlew.bat
  if (Test-Path (Join-Path \$lab 'gradlew')) { Copy-Item (Join-Path \$lab 'gradlew') .\gradlew }
  New-Item -ItemType Directory -Force .\gradle\wrapper | Out-Null
  Copy-Item (Join-Path \$lab 'gradle\wrapper\gradle-wrapper.jar') .\gradle\wrapper\gradle-wrapper.jar
}
# Gradle writes warnings to stderr; under 'Stop' PowerShell would abort on the first one.
\$ErrorActionPreference = 'Continue'
.\gradlew.bat $tasks --console=plain 2>&1 | % { "\$_" } | ? { \$_ -notmatch '^WARNING: |System.Management.Automation.RemoteException' }
exit \$LASTEXITCODE
PS
scp -q -o LogLevel=ERROR "$ps" deskwin:hourly-dual-build.ps1
ssh -o LogLevel=ERROR deskwin 'powershell -NoProfile -ExecutionPolicy Bypass -File hourly-dual-build.ps1'
rc=$?
ssh -o LogLevel=ERROR deskwin 'del hourly-dual-build.ps1' || true
scp -q -o LogLevel=ERROR "deskwin:$REMOTE/app/build/outputs/apk/release/app-release.apk" hourly-dual.apk
ls -la hourly-dual.apk
exit $rc
