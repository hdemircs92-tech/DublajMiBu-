#!/usr/bin/env python3
"""İmza anahtarını depoda saklamadan üretir. GitHub'daki IMZA_SIFRESI gizli değerinden her derlemede AYNI anahtar türetilir;
böylece uygulama güncellemeleri eski sürümün üstüne kurulabilir. Anahtar dosyası hiçbir yere yazılmaz, yalnız derleme
makinesinin geçici klasöründe durur.
Kullanım: python3 imza.py <çıktı.p12> <p12 şifresi>   (IMZA_SIFRESI ortam değişkeninden okunur)"""
import datetime, hashlib, hmac, os, sys

from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.serialization import pkcs12
from cryptography.x509.oid import NameOID

sifre = os.environ.get("IMZA_SIFRESI", "")
if len(sifre) < 8:
    sys.exit("IMZA_SIFRESI gizli değeri yok ya da 8 karakterden kısa.")


class Uretec:
    """HMAC-SHA256 tabanlı belirlenimci rastgele sayı üreteci (aynı şifre -> aynı anahtar)."""
    def __init__(self, tohum):
        self.k = hashlib.sha256(b"dublajmibu-imza-v1|" + tohum).digest()
        self.sayac = 0

    def __call__(self, n):
        cikti = b""
        while len(cikti) < n:
            self.sayac += 1
            cikti += hmac.new(self.k, self.sayac.to_bytes(8, "big"), hashlib.sha256).digest()
        return cikti[:n]


def asal_mi(n, rnd):
    if n < 2:
        return False
    for p in (2, 3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37):
        if n % p == 0:
            return n == p
    d, s = n - 1, 0
    while d % 2 == 0:
        d //= 2
        s += 1
    for _ in range(40):
        a = 2 + int.from_bytes(rnd(128), "big") % (n - 3)
        x = pow(a, d, n)
        if x in (1, n - 1):
            continue
        for _ in range(s - 1):
            x = pow(x, 2, n)
            if x == n - 1:
                break
        else:
            return False
    return True


def asal(rnd, bit, e):
    while True:
        a = int.from_bytes(rnd(bit // 8), "big") | (3 << (bit - 2)) | 1
        if asal_mi(a, rnd) and (a - 1) % e != 0:
            return a


rnd = Uretec(sifre.encode("utf-8"))
E = 65537
p_ = asal(rnd, 1024, E)
q_ = asal(rnd, 1024, E)
while q_ == p_:
    q_ = asal(rnd, 1024, E)
if p_ < q_:
    p_, q_ = q_, p_
d_ = pow(E, -1, (p_ - 1) * (q_ - 1))
anahtar = rsa.RSAPrivateNumbers(p_, q_, d_, d_ % (p_ - 1), d_ % (q_ - 1), pow(q_, -1, p_),
                                rsa.RSAPublicNumbers(E, p_ * q_)).private_key()
ad = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "Dublaj Mi Bu"), x509.NameAttribute(NameOID.ORGANIZATION_NAME, "dublajmibu"),
                x509.NameAttribute(NameOID.COUNTRY_NAME, "TR")])
sertifika = (x509.CertificateBuilder()
             .subject_name(ad).issuer_name(ad)
             .public_key(anahtar.public_key())
             .serial_number(20261203)
             .not_valid_before(datetime.datetime(2026, 1, 1))
             .not_valid_after(datetime.datetime(2056, 1, 1))
             .sign(anahtar, hashes.SHA256()))
p12 = pkcs12.serialize_key_and_certificates(b"dmb", anahtar, sertifika, None,
                                            serialization.BestAvailableEncryption(sys.argv[2].encode()))
with open(sys.argv[1], "wb") as f:
    f.write(p12)
print("imza hazır, sertifika parmak izi (SHA-256):", sertifika.fingerprint(hashes.SHA256()).hex()[:16], "...")
