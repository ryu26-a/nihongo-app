# Kuromoji carica i dizionari come risorse accanto alle sue classi (getResourceAsStream relativo
# al pacchetto): se R8 rinominasse classi o pacchetti, non li troverebbe piu'.
-keep class com.atilika.kuromoji.** { *; }
-dontwarn com.atilika.kuromoji.**

# Il resto dell'app usa solo AndroidX/Compose/Media3 e le classi di sistema
# (HttpURLConnection, org.json, Android Keystore), che hanno gia' le loro regole.
