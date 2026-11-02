# Room y Media3 traen sus propias reglas. OkHttp:
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# --- Flux: R8 activado en release ---
# El código de la app se conserva completo (Room, JSON, reflexión): R8 igual optimiza Compose y librerías.
-keep class com.danilo.fluxiptv.** { *; }
# Decodificador FFmpeg (Media3 lo carga por nombre de clase)
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-keep class org.jellyfin.** { *; }
-dontwarn javax.annotation.**
-dontwarn org.jetbrains.annotations.**
-dontwarn com.google.errorprone.annotations.**
# Clases opcionales que algunas librerías mencionan pero no usan en Android
-ignorewarnings
