# Levanta los emuladores locales de Firebase (Firestore, Auth y Hosting) con un proyecto de prueba.
# No necesita cuenta de Google ni crea nada en la nube.
# La app se conecta a ellos si se instala con:  .\gradlew.bat installDebug -PfirebaseEmulator=10.0.2.2
$ErrorActionPreference = 'Stop'
$jbr = 'C:\Program Files\Android\Android Studio1\jbr'
if (Test-Path $jbr) {
    $env:JAVA_HOME = $jbr
    $env:PATH = "$jbr\bin;$env:PATH"
}
$firebase = Join-Path $HOME 'tools\firebase\firebase.exe'   # ejecutable oficial: https://firebase.tools/bin/win/latest
if (-not (Test-Path $firebase)) { $firebase = 'firebase' }    # o la instalación de npm (npm install -g firebase-tools)
Write-Host "Usando $firebase"
Set-Location $PSScriptRoot
& $firebase emulators:start --project demo-bemu
