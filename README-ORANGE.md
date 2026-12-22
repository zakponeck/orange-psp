# Orange PSP

Emulador PSP para Android creado por **zakponeck**
(vargvikernes05@gmail.com), basado en **PPSSPP** de Henrik
Rydgård y contribuidores, software libre bajo **GPL-2.0 o posterior**
(ver `LICENSE.TXT`). Código fuente completo en este repositorio.
**No incluye juegos ni BIOS**: usa tus propias copias (ISO/CSO/CHD/PBP).

## Qué trae
- Biblioteca con carátulas, recientes y favoritos (PPSSPP).
- Controles táctiles movibles/redimensionables y mando Bluetooth/USB.
- Estados guardados (varios espacios), cheats CWCheat, texturas HD.
- Multijugador adhoc WiFi: en **Orange PSP Extras** generas código de
  sala y ves tu IP para compartirla; en Ajustes → Red activas WLAN/
  adhoc y el invitado escribe la IP del anfitrión. Internet con VPN
  (Tailscale) o reenvío de puertos; puede fallar con CGNAT.
- **Orange PSP Extras** (segundo icono): biblioteca rápida, código/IP
  multijugador, respaldo ZIP de partidas/estados/cheats, Sender WiFi
  con PIN para enviar el respaldo a otro teléfono/PC, guía de
  cheats/estados y créditos.
- Arquitecturas: arm64-v8a, armeabi-v7a y x86_64 en un solo APK.

## Compilar en GitHub Actions
El flujo activo está en `.github/workflows/build.yml` (copia en
`docs/build.yml`): al subir a `main` compila con Gradle
`assembleNormalRelease` firmado, sube el APK como artefacto y publica
la Release. Secretos necesarios: `ORANGE_PSP_KEYSTORE_BASE64` y
`ORANGE_PSP_KEYSTORE_PASSWORD`. En cada versión nueva sube
`VERSION_NAME`/`VERSION_CODE` en el flujo.

Local: JDK 17, SDK/NDK que pide Gradle y
`./gradlew :android:assembleNormalRelease -PRELEASE_STORE_FILE=... -PRELEASE_STORE_PASSWORD=... -PRELEASE_KEY_ALIAS=orange-psp -PRELEASE_KEY_PASSWORD=...`
