# Crea la clave de subida (upload key) para publicar Bemu en Google Play.
# - La contraseña la escribes tú; no se muestra en pantalla.
# - La clave queda en C:\Users\<usuario>\keys\bemu-upload.jks (fuera del proyecto).
# - Escribe keystore.properties en la raíz del proyecto (está en .gitignore) para que Gradle firme.
#
# IMPORTANTE: guarda una copia de bemu-upload.jks y de la contraseña en un lugar seguro
# (por ejemplo, un gestor de contraseñas). Si la pierdes, puedes pedir a Google un reinicio
# de la clave de subida, pero es un trámite lento.
$ErrorActionPreference = 'Stop'

$keytool = 'C:\Program Files\Android\Android Studio1\jbr\bin\keytool.exe'
if (-not (Test-Path $keytool)) { $keytool = 'keytool' }

$keysDir = Join-Path $HOME 'keys'
$jks = Join-Path $keysDir 'bemu-upload.jks'
$alias = 'bemu-upload'
$projectRoot = Split-Path $PSScriptRoot -Parent
$propsFile = Join-Path $projectRoot 'keystore.properties'

if (Test-Path $jks) {
    Write-Host "Ya existe $jks. No la sobrescribo (borrarla te impediría actualizar la app)." -ForegroundColor Yellow
    exit 1
}
New-Item -ItemType Directory -Force $keysDir | Out-Null

function Read-Plain([string]$prompt) {
    $s = Read-Host -AsSecureString $prompt
    [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($s))
}

do {
    $p1 = Read-Plain 'Elige una contraseña para la clave (mínimo 8 caracteres)'
    $p2 = Read-Plain 'Repítela'
    if ($p1 -ne $p2) { Write-Host 'No coinciden. Intenta de nuevo.' -ForegroundColor Yellow }
    elseif ($p1.Length -lt 8) { Write-Host 'Muy corta. Usa al menos 8 caracteres.' -ForegroundColor Yellow }
} while ($p1 -ne $p2 -or $p1.Length -lt 8)

# Válida por ~27 años (Google Play exige que dure más allá de 2033).
# La contraseña va por variable de entorno: así llega intacta aunque tenga espacios o comillas.
$env:BEMU_KS_PASS = $p1
& $keytool '-J-Duser.language=en' -genkeypair -v `
    -keystore $jks -alias $alias -keyalg RSA -keysize 2048 -validity 10000 `
    -storepass:env BEMU_KS_PASS -keypass:env BEMU_KS_PASS -dname 'CN=Bemu, C=CL' | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'keytool no pudo crear la clave.' }

# Formato .properties de Java: "\" se escribe "\\" y el archivo va en ISO-8859-1 (admite ñ y tildes).
$escaped = $p1.Replace('\', '\\')
$content = @(
    "storeFile=$($jks.Replace('\', '/'))"
    "storePassword=$escaped"
    "keyAlias=$alias"
    "keyPassword=$escaped"
) -join "`r`n"
[IO.File]::WriteAllText($propsFile, $content + "`r`n", [Text.Encoding]::GetEncoding('ISO-8859-1'))
$escaped = $null
$p1 = $null; $p2 = $null

Write-Host ''
Write-Host "Listo. Clave creada en $jks" -ForegroundColor Green
Write-Host "Configuración escrita en $propsFile (no se sube a Git)."
Write-Host ''
Write-Host 'Huella SHA-1 de la clave de subida (la necesitaremos para Google Cloud):'
& $keytool '-J-Duser.language=en' -list -v -keystore $jks -alias $alias -storepass:env BEMU_KS_PASS |
    Select-String 'SHA1:'
Write-Host ''
Remove-Item Env:BEMU_KS_PASS -ErrorAction SilentlyContinue
Write-Host 'Haz ahora una copia de seguridad de bemu-upload.jks y de la contraseña.' -ForegroundColor Yellow
