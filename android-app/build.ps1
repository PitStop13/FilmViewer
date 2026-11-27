$ErrorActionPreference = "Stop"

$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$sdk = Join-Path $env:LOCALAPPDATA "Android\Sdk"
$buildTools = Join-Path $sdk "build-tools\35.0.0"
$platformJar = Join-Path $sdk "platforms\android-35\android.jar"
$jbrHome = "C:\Program Files\Android\Android Studio\jbr"
$jbrBin = Join-Path $jbrHome "bin"
$env:JAVA_HOME = $jbrHome
$env:PATH = "$jbrBin;$env:PATH"
$javac = Join-Path $jbrBin "javac.exe"
$keytool = Join-Path $jbrBin "keytool.exe"

$aapt2 = Join-Path $buildTools "aapt2.exe"
$d8 = Join-Path $buildTools "d8.bat"
$zipalign = Join-Path $buildTools "zipalign.exe"
$apksigner = Join-Path $buildTools "apksigner.bat"

$buildDir = Join-Path $root "build"
$resDir = Join-Path $root "res"
$genDir = Join-Path $buildDir "gen"
$objDir = Join-Path $buildDir "obj"
$dexDir = Join-Path $buildDir "dex"
$resZip = Join-Path $buildDir "res.zip"
$unaligned = Join-Path $buildDir "app-unaligned.apk"
$aligned = Join-Path $buildDir "app-aligned.apk"
$outApk = Join-Path (Split-Path -Parent $root) "app\static\sc-panel.apk"
$keystore = Join-Path $root "debug.keystore"

if (Test-Path $buildDir) { Remove-Item -Recurse -Force $buildDir }
New-Item -ItemType Directory -Force -Path $genDir, $objDir, $dexDir | Out-Null

# 1. Generate launcher icons from app/static/logo.png
python -c @"
from pathlib import Path
from PIL import Image
src = Image.open(r'$((Split-Path -Parent $root))\app\static\logo.png').convert('RGBA')
sizes = {'mdpi': 48, 'hdpi': 72, 'xhdpi': 96, 'xxhdpi': 144, 'xxxhdpi': 192}
for density, px in sizes.items():
    out = Path(r'$resDir') / f'mipmap-{density}'
    out.mkdir(parents=True, exist_ok=True)
    bg = Image.new('RGBA', (px, px), (7, 10, 18, 255))
    inner_px = int(px * 0.78)
    inner = src.resize((inner_px, inner_px), Image.Resampling.LANCZOS)
    off = (px - inner_px) // 2
    bg.paste(inner, (off, off), inner)
    bg.save(out / 'ic_launcher.png', 'PNG', optimize=True)
"@

# 2. Compile & link resources
& $aapt2 compile --dir $resDir -o $resZip
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

& $aapt2 link `
    -o $unaligned `
    -I $platformJar `
    --manifest (Join-Path $root "AndroidManifest.xml") `
    --java $genDir `
    $resZip
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

# 3. Compile Java -> class -> classes.dex
$javaFiles = @(Get-ChildItem -Recurse -Filter "*.java" -Path (Join-Path $root "src"), $genDir | ForEach-Object { $_.FullName })
& $javac --release 11 -classpath $platformJar -d $objDir @javaFiles
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

$classFiles = @(Get-ChildItem -Recurse -Filter "*.class" -Path $objDir | ForEach-Object { $_.FullName })
& $d8 --min-api 24 --lib $platformJar --output $dexDir @classFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

# 4. Add classes.dex to APK (using Python zipfile so paths are clean)
python -c @"
import zipfile
with zipfile.ZipFile(r'$unaligned', 'a', compression=zipfile.ZIP_DEFLATED) as zf:
    zf.write(r'$dexDir\classes.dex', 'classes.dex')
"@

# 5. Zipalign
& $zipalign -f -p 4 $unaligned $aligned
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

# 6. Create signing key if missing & sign APK
if (-not (Test-Path $keystore)) {
    & $keytool -genkeypair -v -keystore $keystore -storepass android -alias scpanel -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=SCPanel,O=FilmViewer,C=IT"
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}

& $apksigner sign --ks $keystore --ks-pass pass:android --key-pass pass:android --out $outApk $aligned
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

& $apksigner verify $outApk
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }
$idsig = "$outApk.idsig"
if (Test-Path $idsig) { Remove-Item -Force $idsig }

Write-Host "Built and verified APK at $outApk"
Get-Item $outApk | Select-Object Name, Length
