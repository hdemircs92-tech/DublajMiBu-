package com.dublajmibu.tv

import android.content.Context
import android.graphics.Color

/** Uygulamanın bütün kullanıcı ayarları. Varsayılanlar, hiçbir şeye dokunmadan oynanabilecek şekilde seçildi. */
class Ayarlar(context: Context)
{
	private val sp = context.applicationContext.getSharedPreferences("dublajmibu", Context.MODE_PRIVATE)

	// ---- Oyun ve konsol ----
	var seciliOyun: String
		get() = sp.getString("secili_oyun", "gta6") ?: "gta6"
		set(v) = sp.edit().putString("secili_oyun", v).apply()

	var psnHesapId: String?
		get() = sp.getString("psn_hesap_id", null)
		set(v) = sp.edit().putString("psn_hesap_id", v).apply()

	var psnHesapAdi: String?
		get() = sp.getString("psn_hesap_adi", null)
		set(v) = sp.edit().putString("psn_hesap_adi", v).apply()

	val sonKonsolAdres: String? get() = sp.getString("son_konsol_adres", null)
	val sonKonsolPs5: Boolean get() = sp.getBoolean("son_konsol_ps5", true)
	val sonKonsolKayitId: Long get() = sp.getLong("son_konsol_kayit", -1L)

	fun sonKonsolKaydet(adres: String, ps5: Boolean, kayitId: Long)
	{
		sp.edit().putString("son_konsol_adres", adres).putBoolean("son_konsol_ps5", ps5).putLong("son_konsol_kayit", kayitId).apply()
	}

	// ---- Görüntü ----
	/** 0 = otomatik (önce HDMI, olmazsa Remote Play görüntüsü), 1 = her zaman HDMI, 2 = her zaman Remote Play görüntüsü */
	var gorunumKipi: Int
		get() = sp.getInt("gorunum_kipi", 0)
		set(v) = sp.edit().putInt("gorunum_kipi", v).apply()

	/** Seçilen HDMI girişinin kimliği (boşsa görüntü gelen ilk HDMI girişi bulunur) */
	var hdmiGirisi: String?
		get() = sp.getString("hdmi_girisi", null)
		set(v) = sp.edit().putString("hdmi_girisi", v).apply()

	/** HDMI kipinde ses: 0 = TV'nin kendi HDMI sesi (önerilen), 1 = Remote Play sesi */
	var hdmiSesKaynagi: Int
		get() = sp.getInt("hdmi_ses", 0)
		set(v) = sp.edit().putInt("hdmi_ses", v).apply()

	/** Remote Play çözünürlüğü: 0 = 720p, 1 = 1080p (okuma daha net, ağ daha çok yorulur) */
	var cozunurluk: Int
		get() = sp.getInt("cozunurluk", 1)
		set(v) = sp.edit().putInt("cozunurluk", v).apply()

	// ---- Altyazı görünümü ----
	/** Altyazının dikey yeri: ekran yüksekliğinin yüzdesi (altyazının alt kenarı) */
	var altyaziKonum: Int
		get() = sp.getInt("altyazi_konum", 92)
		set(v) = sp.edit().putInt("altyazi_konum", v.coerceIn(10, 98)).apply()

	/** Yazı boyutu: ekran yüksekliğinin binde kaçı */
	var altyaziBoyut: Int
		get() = sp.getInt("altyazi_boyut", 34)
		set(v) = sp.edit().putInt("altyazi_boyut", v.coerceIn(18, 70)).apply()

	var yaziRengi: Int
		get() = sp.getInt("yazi_rengi", Color.WHITE)
		set(v) = sp.edit().putInt("yazi_rengi", v).apply()

	var isimRengi: Int
		get() = sp.getInt("isim_rengi", Color.rgb(0x38, 0xD9, 0xFF))
		set(v) = sp.edit().putInt("isim_rengi", v).apply()

	var arkaRengi: Int
		get() = sp.getInt("arka_rengi", Color.rgb(0x0B, 0x0F, 0x1A))
		set(v) = sp.edit().putInt("arka_rengi", v).apply()

	/** Arka fon opaklığı yüzde (0 = arka fon yok, yazı konturlu) */
	var arkaOpaklik: Int
		get() = sp.getInt("arka_opaklik", 80)
		set(v) = sp.edit().putInt("arka_opaklik", v.coerceIn(0, 100)).apply()

	/** 0 = Sans, 1 = Sans kalın, 2 = Dar (condensed), 3 = Serif, 4 = Yuvarlak */
	var yaziTipi: Int
		get() = sp.getInt("yazi_tipi", 1)
		set(v) = sp.edit().putInt("yazi_tipi", v).apply()

	/** İngilizce altyazının üstünü tamamen kapatan koyu şerit */
	var ingilizceyiKapat: Boolean
		get() = sp.getBoolean("ingilizceyi_kapat", true)
		set(v) = sp.edit().putBoolean("ingilizceyi_kapat", v).apply()

	var konusanGoster: Boolean
		get() = sp.getBoolean("konusan_goster", true)
		set(v) = sp.edit().putBoolean("konusan_goster", v).apply()

	// ---- Ekran çevirisi ----
	var ekranCevirisi: Boolean
		get() = sp.getBoolean("ekran_cevirisi", true)
		set(v) = sp.edit().putBoolean("ekran_cevirisi", v).apply()

	var altyaziCevirisi: Boolean
		get() = sp.getBoolean("altyazi_cevirisi", true)
		set(v) = sp.edit().putBoolean("altyazi_cevirisi", v).apply()

	/** Veritabanında olmayan yazılar cihazın kendi çevirmeniyle çevrilsin mi */
	var cihazCevirmeni: Boolean
		get() = sp.getBoolean("cihaz_cevirmeni", true)
		set(v) = sp.edit().putBoolean("cihaz_cevirmeni", v).apply()

	// ---- Diğer ----
	var ilkKurulumBitti: Boolean
		get() = sp.getBoolean("ilk_kurulum", false)
		set(v) = sp.edit().putBoolean("ilk_kurulum", v).apply()

	var tanilamaAcik: Boolean
		get() = sp.getBoolean("tanilama", false)
		set(v) = sp.edit().putBoolean("tanilama", v).apply()

	fun altyaziStiliniSifirla()
	{
		sp.edit().remove("altyazi_konum").remove("altyazi_boyut").remove("yazi_rengi").remove("isim_rengi")
			.remove("arka_rengi").remove("arka_opaklik").remove("yazi_tipi").apply()
	}
}
