#!/usr/bin/env python3
"""Dublaj Mı Bu? TV: chiaki-ng Android uygulamasının üstüne bizim eklerimizi uygular.
Kullanım: python3 patch/apply.py <chiaki-ng klasörü>
Her değişiklik kontrol edilir; beklenen metin bulunamazsa derleme hemen ve açık bir mesajla durur."""
import base64, json, os, re, shutil, sys

KOK = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CH = os.path.abspath(sys.argv[1])
AND = os.path.join(CH, "android")
MAIN = os.path.join(AND, "app", "src", "main")
SURUM = json.load(open(os.path.join(KOK, "surum.json"), encoding="utf-8"))


def oku(y):
    return open(y, encoding="utf-8").read()


def yaz(y, s):
    os.makedirs(os.path.dirname(y), exist_ok=True)
    open(y, "w", encoding="utf-8").write(s)


def degistir(y, eski, yeni, say=1):
    s = oku(y)
    n = s.count(eski)
    if n != say:
        sys.exit(f"YAMA HATASI: {os.path.relpath(y, CH)} içinde beklenen metin {say} kez değil {n} kez bulundu:\n{eski[:200]}")
    yaz(y, s.replace(eski, yeni))


# 1) Bizim kaynaklarımız
for alt in ("java", "res", "assets"):
    kaynak = os.path.join(KOK, "app", alt)
    if os.path.isdir(kaynak):
        shutil.copytree(kaynak, os.path.join(MAIN, alt), dirs_exist_ok=True)

# base64 ile saklanan ikili dosyalar (simgeler): app/ikili/<yol>.b64 -> src/main/<yol>
ikili = os.path.join(KOK, "app", "ikili")
for kok_, _, dosyalar in os.walk(ikili):
    for d in dosyalar:
        if d.endswith(".b64"):
            g = os.path.join(kok_, d)
            hedef = os.path.join(MAIN, os.path.relpath(g, ikili)[:-4])
            os.makedirs(os.path.dirname(hedef), exist_ok=True)
            open(hedef, "wb").write(base64.b64decode(oku(g)))

# 2) build.gradle
g = os.path.join(AND, "app", "build.gradle")
degistir(g, 'applicationId "com.metallic.chiaki"', 'applicationId "com.dublajmibu.tv"')
degistir(g, "versionCode 12", f"versionCode {int(SURUM['kod'])}")
degistir(g, "versionName chiakiVersion", f'versionName "{SURUM["ad"]}"')
degistir(g, "minifyEnabled true", "minifyEnabled false")
degistir(g, "    buildFeatures {\n        viewBinding true", "    buildFeatures {\n        buildConfig true\n        viewBinding true")
degistir(g, "    implementation libs.oboe\n", """    implementation libs.oboe

    // Dublaj Mı Bu?
    implementation 'com.google.mlkit:text-recognition:16.0.1'
    implementation 'com.google.mlkit:translate:17.0.3'
    implementation 'com.google.zxing:core:3.5.3'
    implementation 'org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1'
""")

# 3) Manifest
m = os.path.join(MAIN, "AndroidManifest.xml")
degistir(m, """                <category android:name="android.intent.category.LAUNCHER" />
                <category android:name="android.intent.category.LEANBACK_LAUNCHER" />
""", "")
degistir(m, 'android:authorities="com.metallic.chiaki.fileprovider"', 'android:authorities="com.dublajmibu.tv.fileprovider"')
degistir(m, '<uses-permission android:name="android.permission.INTERNET" />', """<uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />
    <uses-feature android:name="android.software.live_tv" android:required="false" />""")
degistir(m, 'android:theme="@style/AppTheme"', 'android:theme="@style/AppTheme"\n        android:usesCleartextTraffic="false"')
degistir(m, """        <activity
            android:name=".settings.SettingsActivity" />""", """        <activity
            android:name=".settings.SettingsActivity" />

        <activity
            android:name="com.dublajmibu.tv.PanelActivity"
            android:theme="@style/DmbTema"
            android:exported="true"
            android:screenOrientation="landscape"
            android:configChanges="keyboard|keyboardHidden|orientation|screenSize|navigation">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
                <category android:name="android.intent.category.LEANBACK_LAUNCHER" />
            </intent-filter>
        </activity>

        <activity
            android:name="com.dublajmibu.tv.OyunActivity"
            android:theme="@style/DmbOyunTema"
            android:screenOrientation="landscape"
            android:configChanges="keyboard|keyboardHidden|orientation|screenSize|navigation" />

        <activity
            android:name="com.dublajmibu.tv.SeffafOyunActivity"
            android:theme="@style/DmbSeffafTema"
            android:taskAffinity="com.dublajmibu.tv.katman"
            android:launchMode="singleTask"
            android:configChanges="keyboard|keyboardHidden|orientation|screenSize|navigation" />

        <activity
            android:name="com.dublajmibu.tv.QrGirisActivity"
            android:theme="@style/DmbTema"
            android:configChanges="keyboard|keyboardHidden|orientation|screenSize|navigation" />

        <activity
            android:name="com.dublajmibu.tv.PsnGirisActivity"
            android:theme="@style/DmbTema"
            android:configChanges="keyboard|keyboardHidden|orientation|screenSize|navigation" />""")

degistir(m, 'android:icon="@mipmap/ic_launcher"', 'android:icon="@drawable/dmb_ikon"')
degistir(m, 'android:roundIcon="@mipmap/ic_launcher_round"', 'android:roundIcon="@drawable/dmb_ikon"')
degistir(m, 'android:banner="@mipmap/atv_banner"', 'android:banner="@drawable/dmb_banner"')

# 4) Uygulama adı, dosya sağlayıcı yolu
st = os.path.join(MAIN, "res", "values", "strings.xml")
degistir(st, '<string name="app_name">Chiaki</string>', '<string name="app_name">Dublaj Mı Bu?</string>')
degistir(os.path.join(MAIN, "java", "com", "metallic", "chiaki", "common", "LogManager.kt"),
         'val fileProviderAuthority = "com.metallic.chiaki.fileprovider"', 'val fileProviderAuthority = "com.dublajmibu.tv.fileprovider"')
degistir(os.path.join(MAIN, "res", "xml", "filepaths.xml"), "</paths>",
         '    <cache-path\n        name="guncelleme"\n        path="guncelleme/"/>\n</paths>')

# 5) Konsol listesinden bağlanınca bizim oyun ekranımız açılır
ma = os.path.join(MAIN, "java", "com", "metallic", "chiaki", "main", "MainActivity.kt")
degistir(ma, """				Intent(this, StreamActivity::class.java).let {
					it.putExtra(StreamActivity.EXTRA_CONNECT_INFO, connectInfo)
					startActivity(it)
				}""", """				com.dublajmibu.tv.Ayarlar(this).sonKonsolKaydet(host.host, host.isPS5, registeredHost.id)
				Intent(this, com.dublajmibu.tv.OyunActivity::class.java).let {
					it.putExtra(StreamActivity.EXTRA_CONNECT_INFO, connectInfo)
					startActivity(it)
				}""")

# 6) Eşleştirme ekranı: PlayStation girişinden gelen hesap kimliği kendiliğinden yazılır, PS5 seçili gelir
ra = os.path.join(MAIN, "java", "com", "metallic", "chiaki", "regist", "RegistActivity.kt")
degistir(ra, """		binding.registButton.setOnClickListener { doRegist() }
""", """		binding.registButton.setOnClickListener { doRegist() }
		com.dublajmibu.tv.Ayarlar(this).psnHesapId?.let { binding.psnIdEditText.setText(it) }
""")

# 6b) Remote Play istemci kimliği chiaki-ng'nin kendi betiğinden alınır (depoda tutulmaz)
pb = oku(os.path.join(CH, "scripts", "psn-account-id.py"))
ik = re.search(r'CLIENT_ID\s*=\s*"([^"]+)"', pb)
sr = re.search(r'CLIENT_SECRET\s*=\s*"([^"]+)"', pb)
if not ik or not sr:
    sys.exit("YAMA HATASI: chiaki-ng psn-account-id.py içinde istemci kimliği bulunamadı")
yaz(os.path.join(MAIN, "java", "com", "dublajmibu", "tv", "PsnSabit.kt"),
    "package com.dublajmibu.tv\n\nobject PsnSabit\n{\n\tconst val ISTEMCI = \"%s\"\n\tconst val SIR = \"%s\"\n}\n" % (ik.group(1), sr.group(1)))

# 7) Ses: HDMI kipinde Remote Play sesi kısılır (TV zaten PS5'in kendi sesini çalıyor)
ao = os.path.join(MAIN, "cpp", "audio-output.cpp")
degistir(ao, """extern "C" void android_chiaki_audio_output_frame(int16_t *buf, size_t samples_count, void *audio_output)
{
	auto ao = reinterpret_cast<AudioOutput *>(audio_output);
""", """static volatile float dmb_ses_seviyesi = 1.0f;

extern "C" JNIEXPORT void JNICALL Java_com_dublajmibu_tv_DmbSes_seviyeAyarla(JNIEnv *env, jclass cls, jfloat seviye)
{
	dmb_ses_seviyesi = seviye < 0.0f ? 0.0f : (seviye > 1.0f ? 1.0f : seviye);
}

extern "C" void android_chiaki_audio_output_frame(int16_t *buf, size_t samples_count, void *audio_output)
{
	auto ao = reinterpret_cast<AudioOutput *>(audio_output);
	float seviye_ = dmb_ses_seviyesi;
	if(seviye_ < 0.999f)
	{
		for(size_t i_ = 0; i_ < samples_count; i_++)
			buf[i_] = (int16_t)((float)buf[i_] * seviye_);
	}
""")
s = oku(ao)
if "#include <jni.h>" not in s:
    yaz(ao, "#include <jni.h>\n" + s)

print("Dublaj Mı Bu? ekleri uygulandı:", SURUM)
