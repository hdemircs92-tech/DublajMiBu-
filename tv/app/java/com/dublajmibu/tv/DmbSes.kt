package com.dublajmibu.tv

/** Remote Play sesinin seviyesi (0..1). HDMI kipinde TV zaten PS5'in kendi sesini çaldığı için Remote Play sesi kısılır. */
object DmbSes
{
	init { System.loadLibrary("chiaki-jni") }

	@JvmStatic external fun seviyeAyarla(seviye: Float)

	fun ayarla(seviye: Float)
	{
		try { seviyeAyarla(seviye) } catch(e: Throwable) { }
	}
}
