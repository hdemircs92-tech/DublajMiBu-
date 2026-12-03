#!/usr/bin/env bash
# Dublaj Mı Bu? TV: APK derleme betiği (GitHub Actions çalıştırır). Bütün çıktı derleme.log'a yazılır.
set -euo pipefail
CHIAKI_COMMIT=43728af2e639fecb8a7af1cd68c29820a40de973
KOK="$(pwd)"
set -x
# GitHub'ın makinesinde Java 17 ve Android SDK hazır kurulu gelir
export JAVA_HOME="${JAVA_HOME_17_X64:-$JAVA_HOME}"
export ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
java -version
which sdkmanager

echo "== 1/6 chiaki-ng indiriliyor"
rm -rf chiaki
git clone -q https://github.com/streetpea/chiaki-ng chiaki
git -C chiaki checkout -q "$CHIAKI_COMMIT"
git -C chiaki submodule update --init third-party/nanopb third-party/jerasure third-party/gf-complete third-party/curl android/app/src/main/cpp/oboe
sudo apt-get update -qq
sudo apt-get install -y -qq protobuf-compiler > /dev/null
python3 -m pip install --quiet 'protobuf>=5,<6'
protoc --version

echo "== 2/6 Android araçları"
yes | sdkmanager --licenses > /dev/null 2>&1 || true
sdkmanager --install "ndk;28.2.13676358" "cmake;3.22.1" "platforms;android-35" "build-tools;35.0.0" > /dev/null

echo "== 3/6 eklerimiz uygulanıyor"
python3 tv/patch/apply.py chiaki
python3 -m pip install --quiet pillow cryptography
curl -fsSL -o "$RUNNER_TEMP/montserrat.ttf" "https://github.com/google/fonts/raw/main/ofl/montserrat/Montserrat%5Bwght%5D.ttf"
python3 tv/patch/ikonlar.py "$RUNNER_TEMP/montserrat.ttf" chiaki/android/app/src/main/res/drawable-nodpi

echo "== 4/6 imza"
P12_SIFRE=$(openssl rand -hex 16)
set +x
IMZA_SIFRESI="${IMZA_SIFRESI:-}"
if [ ${#IMZA_SIFRESI} -lt 8 ]; then
  echo "YAMA HATASI: imza şifresi (IMZA_SIFRESI) yok ya da 8 karakterden kısa. Geçici imzayla derlenmez: güncellemeler bozulur."
  exit 1
fi
python3 tv/patch/imza.py "$RUNNER_TEMP/dmb.p12" "$P12_SIFRE"
set -x
{
  echo "sdk.dir=$ANDROID_HOME"
  echo "chiakiKeystore=$RUNNER_TEMP/dmb.p12"
  echo "chiakiKeystorePW=$P12_SIFRE"
  echo "chiakiKeyAlias=dmb"
  echo "chiakiKeyPW=$P12_SIFRE"
} > chiaki/android/local.properties

echo "== 5/6 derleme"
cd chiaki/android
chmod +x gradlew
./gradlew assembleRelease --no-daemon --stacktrace --console=plain
cd "$KOK"

echo "== 6/6 APK"
mkdir -p cikti
cp chiaki/android/app/build/outputs/apk/release/*.apk cikti/DublajMiBu-TV.apk
ls -la cikti
