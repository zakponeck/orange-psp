# Orange PSP

Emulador PSP para Android creado por **zakponeck**
(vargvikernes05@gmail.com), basado en **PPSSPP** de Henrik
Rydgård y contribuidores, software libre bajo **GPL-2.0 o posterior**
(ver `LICENSE.TXT`). Código fuente completo en este repositorio.
**No incluye juegos ni BIOS**: usa tus propias copias (ISO/CSO/CHD/PBP).

## Qué trae
- **v1.4.8 (pulido)**: buscar trucos en Extras ahora ignora acentos y acepta varias palabras, y nuevo botón **Novedades de esta versión** en Extras. Créditos zakponeck + vargvikernes05@gmail.com, núcleo PPSSPP GPL-2.0+. Sin juegos ni BIOS.
- **v1.4.7 (pulido)**: un solo diálogo a la vez en Extras (doble toque ya no apila menús), Sender ya no puede arrancar dos veces mientras se prepara, botón de pausa/menú siempre visible (ocultar botón por botón sin perder el menú; Reiniciar juego sigue visible en pausa con confirmación), nuevo **Liberar espacio** en Extras (caché y temporales; los juegos se leen en su sitio sin duplicar), insets con corte de pantalla en horizontal y doble toque en un juego ya no lo abre dos veces. Multijugador sigue siendo adhoc por código/IP, sin venderlo como Wi-Fi real. Créditos zakponeck + vargvikernes05@gmail.com, núcleo PPSSPP GPL-2.0+. Sin juegos ni BIOS.
- **v1.4.6 (pulido)**: Sender WiFi ahora se puede apagar desde Extras (antes quedaba sirviendo el respaldo hasta salir o 10 min), PIN fijo por sesión, tope de 4 conexiones y ruta exacta; Buscar actualización con respuesta acotada. Créditos zakponeck + vargvikernes05@gmail.com. Sin juegos ni BIOS.
- **v1.4.5 (más Extras y correcciones)**: controles que no quedan
  pegados al pausar, sin cola de audio en pausa, respaldo/restauración
  atómicos con rollback, actualización Orange desde GitHub Releases,
  permisos muertos fuera, y en Extras: portadas por lote, buscar/activar
  trucos, clip de 5 s desde pausa convertido a GIF/MP4, respaldo
  automático local/WebDAV opcional cifrado, perfiles C75 por juego,
  colecciones, temas, estadísticas/logros ampliados y sala con nombre.
  Contraseña/espectador de sala no se fingen: sin servidor/relay no son
  viables en adhoc.
- **v1.4.4 (reiniciar visible)**: botón **Reiniciar juego** siempre
  visible en el menú de pausa (vertical y horizontal), ya no escondido
  tras el botón «…». Pide confirmación siempre, en español claro: tu
  partida guardada y tus estados guardados se conservan, el progreso
  sin guardar se pierde, y el juego reinicia sin cerrar la app.
- **v1.4.3 (pulido)**: diálogos propios Orange en todo Extras (sin
  diálogos del sistema), campos de texto propios, sin marca del
  núcleo en ningún texto de Extras fuera de Créditos, estado visible
  bajo la portada, anti doble-toque, IP precargada y listados
  (parches/versiones/cheats) y respaldo del Sender fuera del hilo de
  pantalla: Extras responde al instante.
- **v1.4.2 (pulido)**: portada de Extras sin marca del núcleo
  (créditos PPSSPP/Henrik solo en Créditos), versión real instalada
  en Extras, trabajo pesado en un solo hilo (sin escaneos/ZIP
  compitiendo, menos batería), Sender se apaga solo a los 10 min
  sin uso, splash sin asignaciones por frame, Extras redimensionable
  (pantalla dividida/plegable) e insets reforzados.
- **v1.4.1 (splash propio)**: pantalla de carga original Orange PSP
  con naranja y zakponeck; ya no dice PPSSPP, Henrik, GPL ni la web
  en el splash (esos créditos quedan solo en el menú Créditos).
- **v1.4.0 (identidad propia)**: portada sin nombre/icono del creador
  del núcleo (naranja propia, versión Orange PSP), menú con
  distribución distinta (Extras primero, menú a la izquierda en
  horizontal, Abrir juego/Ajustes/Créditos) y créditos de PPSSPP
  solo dentro del menú Créditos.
- **v1.3.1 (pulido)**: Extras con insets reales (barra de estado y
  navegación, gestos o 3 botones), rotación sin recrear la pantalla,
  tamaños en dp, textos completos, biblioteca más rápida sin
  duplicados ni doble escaneo, ripple naranja y créditos/versión en
  la portada de Extras.
- Biblioteca con carátulas, recientes y favoritos (PPSSPP).
- Controles táctiles movibles/redimensionables y mando Bluetooth/USB.
- Estados guardados (varios espacios), cheats CWCheat, texturas HD.
- Multijugador adhoc WiFi: en **Orange Extras** generas código de
  sala y ves tu IP para compartirla; en Ajustes → Red activas WLAN/
  adhoc y el invitado escribe la IP del anfitrión. Internet con VPN
  (Tailscale) o reenvío de puertos; puede fallar con CGNAT.
- **Orange Extras** (botón en el menú principal, una sola app/icono):
  biblioteca rápida, colecciones, portadas por lote, sala multijugador
  con nombre e invitación completa (código + IP + pasos, unirse por IP),
  buscar/activar trucos, capturas y clips GIF/MP4, perfiles C75 por
  juego, temas, respaldo ZIP atómico y automático, Sender WiFi con PIN,
  actualización Orange y créditos.
- **Texturas HD** (Extras): lista packs por juego, importa ZIP
  (con carpeta `<ID>/textures.ini` o textures.ini suelto pidiendo el ID)
  y activa/desactiva por juego escribiendo su config de PPSSPP
  (`PSP/SYSTEM/<ID>_ppsspp.ini`).
- **Parches de traducción** (Extras): aplica parches IPS sobre una copia
  de tu juego (original intacto) y gestiona xdelta/PPF/BPS/UPS con guía
  (esos no se aplican dentro de la app todavía; PPSSPP tampoco en vivo).
- **Perfil y logros locales** (Extras): nivel/XP y logros derivados de
  tus archivos y acciones; RetroAchievements va aparte en Ajustes.
- **Sincronización** (Extras): versiones de respaldo con fecha y
  retención, restauración atómica desde ZIP, WebDAV manual (la clave no
  se guarda) y respaldo automático local con JobScheduler; WebDAV
  automático solo si se activa, con clave cifrada por Android Keystore.
- Arquitecturas: arm64-v8a, armeabi-v7a y x86_64 en un solo APK.

## Compilar en GitHub Actions
El flujo activo está en `.github/workflows/build.yml` (copia en
`docs/build.yml`): al subir a `orange-main` compila y verifica el APK;
al subir una etiqueta `v*` publica la Release. Secretos necesarios:
`ORANGE_PSP_KEYSTORE_BASE64` y `ORANGE_PSP_KEYSTORE_PASSWORD`. En cada
versión nueva sube `VERSION_NAME`/`VERSION_CODE` del flujo junto con
`versionName`/`versionCode` de Gradle y `ORANGE_PSP_VERSION`.

Local: JDK 17, SDK/NDK que pide Gradle y
`./gradlew :android:assembleNormalRelease -PRELEASE_STORE_FILE=... -PRELEASE_STORE_PASSWORD=... -PRELEASE_KEY_ALIAS=orange-psp -PRELEASE_KEY_PASSWORD=...`
