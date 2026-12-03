# -*- coding: utf-8 -*-
"""Dublaj Mı Bu? TV için GTA 6 hazır çeviri paketini hazırlar (PC'de, bir kez).
Girdi : gta6_diyalog.db (hikâye/oyun metni çevirileri) + DublajMiBu klasöründeki ek_kutu_*.json (menü, görev, telefon yazıları)
Çıktı : DublajMiBu klasöründe gta6_tv.zip  ->  GitHub'da DublajMiBu-TV deposunun 'tv-veri-gta6' yayınına yüklenir.
Anahtar, ses ya da kişisel bilgi içermez; yalnız İngilizce-Türkçe metin eşleşmeleri vardır."""
import json, os, re, sqlite3, sys, time, zipfile

KLASOR = os.path.dirname(os.path.abspath(__file__))
_TON = re.compile(r"~[^~\s]{1,40}~")


def norm(s):
    s = str(s or "").replace("’", "'").replace("‘", "'").replace("“", '"').replace("”", '"')
    s = _TON.sub(" ", s)
    s = re.sub(r"\(?\b\d+\s*/\s*\d+\b\)?", " ", s)
    s = re.sub(r"[^\w' ]+", " ", s.lower())
    return re.sub(r"\s+", " ", s).strip().strip("' ")


def db_bul():
    ev = os.path.expanduser("~")
    kokler = [KLASOR, os.path.dirname(KLASOR), os.path.join(ev, "Desktop"), os.path.join(ev, "Masaüstü"),
              os.path.join(ev, "OneDrive", "Desktop"), os.path.join(ev, "Downloads")]
    for kok in kokler:
        aday = [os.path.join(kok, "gta6_diyalog.db")]
        try:
            for a in os.listdir(kok):
                alt = os.path.join(kok, a)
                if os.path.isdir(alt):
                    aday.append(os.path.join(alt, "gta6_diyalog.db"))
                    try:
                        aday += [os.path.join(alt, b, "gta6_diyalog.db") for b in os.listdir(alt) if os.path.isdir(os.path.join(alt, b))]
                    except OSError:
                        pass
        except OSError:
            pass
        for y in aday:
            if os.path.isfile(y):
                return y
    return None


def main():
    t0 = time.time()
    cikti = os.path.join(KLASOR, "gta6_tv.db")
    if os.path.exists(cikti):
        os.remove(cikti)
    d = sqlite3.connect(cikti)
    d.execute("CREATE TABLE metin(n TEXT PRIMARY KEY, bas TEXT, en TEXT, tr TEXT, tur INTEGER)")
    d.execute("CREATE TABLE kalip(en TEXT, tr TEXT)")
    d.execute("CREATE TABLE bilgi(ad TEXT PRIMARY KEY, deger TEXT)")
    say = {"diyalog": 0, "ekran": 0, "kalip": 0}

    def ekle(en, tr, tur):
        n = norm(en)
        if len(n) < 2 or not tr or not str(tr).strip():
            return
        cur = d.execute("INSERT OR IGNORE INTO metin VALUES (?,?,?,?,?)", (n, n[:12], str(en), str(tr).strip(), tur))
        if cur.rowcount:
            say["diyalog" if tur == 0 else "ekran"] += 1

    # 1) Kullanıcının oyunda öğrendiği ve paketteki ekran yazıları önce (menü / görev / telefon: en çok bunlar görülür)
    for ad in ("ek_kutu_ogrenilen.json", "ek_kutu_hazir.json"):
        y = os.path.join(KLASOR, ad)
        if os.path.isfile(y):
            try:
                for k, v in json.load(open(y, encoding="utf-8")).items():
                    if isinstance(v, list) and len(v) == 2:
                        ekle(v[0], v[1], 1)
            except Exception as h:
                print(f"  {ad} okunamadı: {h}")
    y = os.path.join(KLASOR, "ek_kutu_liste.json")
    if os.path.isfile(y):
        try:
            for k in json.load(open(y, encoding="utf-8")).get("izin", []):
                en, tr = str(k.get("en", "")), str(k.get("tr", "") or "")
                if not tr:
                    continue
                if _TON.search(en):
                    d.execute("INSERT INTO kalip VALUES (?,?)", (en, tr))
                    say["kalip"] += 1
                else:
                    ekle(en, tr, 1)
        except Exception as h:
            print(f"  ek_kutu_liste.json okunamadı: {h}")

    # 2) Oyunun bütün çevrilmiş metni (diyaloglar, görev açıklamaları, mesajlar)
    kaynak = db_bul()
    if kaynak:
        print(f"Kaynak: {kaynak}")
        import pathlib
        k = sqlite3.connect(pathlib.Path(os.path.abspath(kaynak)).as_uri() + "?mode=ro", uri=True, timeout=30)
        for en, tr in k.execute("SELECT s.en, c.tr FROM satirlar s JOIN ceviri c ON c.satir_id = s.id "
                                "WHERE c.tr IS NOT NULL AND c.tr != '' AND length(s.en) <= 600"):
            ekle(en, tr, 0)
        k.close()
    else:
        print("UYARI: gta6_diyalog.db bulunamadı; paket yalnız ekran yazılarıyla hazırlanıyor.")

    d.execute("CREATE INDEX metin_bas ON metin(bas)")
    d.execute("INSERT INTO bilgi VALUES ('olusturma', ?)", (time.strftime("%Y-%m-%d %H:%M"),))
    d.commit()
    d.execute("VACUUM")
    d.close()

    zip_ = os.path.join(KLASOR, "gta6_tv.zip")
    with zipfile.ZipFile(zip_, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        z.write(cikti, "gta6_tv.db")
    os.remove(cikti)
    mb = os.path.getsize(zip_) / 1048576
    print(f"\nHAZIR: {zip_}  ({mb:.1f} MB, {time.time() - t0:.0f} sn)")
    print(f"  diyalog/oyun metni: {say['diyalog']}   ekran yazısı: {say['ekran']}   kalıp: {say['kalip']}")
    print("\nŞimdi bu dosyayı GitHub'a yükle:")
    print("  https://github.com/hdemircs92-tech/DublajMiBu-/releases/new?tag=tv-veri-gta6")
    print("  Başlık: GTA 6 hazır çeviri  ->  dosyayı sürükle  ->  Publish release")


if __name__ == "__main__":
    main()
    if sys.stdin and sys.stdin.isatty():
        input("\nKapatmak için Enter'a bas...")
