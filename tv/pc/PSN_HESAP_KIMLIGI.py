# -*- coding: utf-8 -*-
"""TV'deki giriş sayfası açılmazsa: PlayStation hesap kimliğini PC'de bulur (Remote Play eşleştirmesi için).
Giriş Sony'nin kendi sayfasında, senin tarayıcında yapılır; şifren bu betiğe gelmez.
Remote Play'in herkese açık istemci kimliği chiaki-ng'nin kendi deposundan okunur."""
import base64, json, re, sys, urllib.parse, urllib.request, webbrowser

KAYNAK = "https://raw.githubusercontent.com/streetpea/chiaki-ng/main/scripts/psn-account-id.py"
YONLENDIRME = "https://remoteplay.dl.playstation.net/remoteplay/redirect"
JETON = "https://auth.api.sonyentertainmentnetwork.com/2.0/oauth/token"


def main():
    metin = urllib.request.urlopen(KAYNAK, timeout=30).read().decode("utf-8")
    istemci = re.search(r'CLIENT_ID\s*=\s*"([^"]+)"', metin).group(1)
    sir = re.search(r'CLIENT_SECRET\s*=\s*"([^"]+)"', metin).group(1)
    giris = ("https://auth.api.sonyentertainmentnetwork.com/2.0/oauth/authorize?service_entity=urn:service-entity:psn"
             f"&response_type=code&client_id={istemci}&redirect_uri={YONLENDIRME}&scope=psn:clientapp"
             "&request_locale=tr_TR&ui=pr&service_logo=ps&layout_type=popup&smcid=remoteplay&prompt=always&PlatformPrivacyWs1=minimal&")
    print("1) Tarayıcında PlayStation giriş sayfası açılıyor. Hesabınla giriş yap.")
    print("2) Giriş bitince sayfa boş ya da hata gibi görünebilir; bu normal.")
    print("   Adres çubuğundaki adresin TAMAMINI kopyala (remoteplay.dl.playstation.net ile başlar).\n")
    webbrowser.open(giris)
    adres = input("Kopyaladığın adresi buraya yapıştır ve Enter'a bas:\n> ").strip()
    kod = urllib.parse.parse_qs(urllib.parse.urlparse(adres).query).get("code", [None])[0]
    if not kod:
        print("\nAdreste 'code=' bulunamadı. Baştan dene; adresi eksiksiz kopyala.")
        return
    yetki = "Basic " + base64.b64encode(f"{istemci}:{sir}".encode()).decode()
    govde = urllib.parse.urlencode({"grant_type": "authorization_code", "code": kod, "redirect_uri": YONLENDIRME}).encode()
    istek = urllib.request.Request(JETON, data=govde, headers={"Authorization": yetki, "Content-Type": "application/x-www-form-urlencoded"})
    jeton = json.loads(urllib.request.urlopen(istek, timeout=30).read())["access_token"]
    istek = urllib.request.Request(JETON + "/" + urllib.parse.quote(jeton), headers={"Authorization": yetki})
    bilgi = json.loads(urllib.request.urlopen(istek, timeout=30).read())
    kimlik = base64.b64encode(int(bilgi["user_id"]).to_bytes(8, "little")).decode()
    print("\n" + "=" * 50)
    print(f"  Hesap: {bilgi.get('online_id', '')}")
    print(f"  TV'ye yazılacak kimlik:   {kimlik}")
    print("=" * 50)
    print("\nTV'de: PS5 bağlantısı → Kimliği elle gir → bu 12 karakteri aynen yaz (büyük/küçük harf önemli).")


if __name__ == "__main__":
    try:
        main()
    except Exception as h:
        print("\nHata:", h)
    if sys.stdin and sys.stdin.isatty():
        input("\nKapatmak için Enter'a bas...")
