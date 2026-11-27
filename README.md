# Alexa Google TV MQTT Remote

Control remoto por voz **100% gratuito y privado** para controlar cualquier televisor **Google TV / Android TV** (probado en Panasonic QLED Google TV) desde un dispositivo **Amazon Echo / Alexa** en español (`es-US`, `es-MX`, `es-ES`) e inglés (`en-US`), **sin suscripciones ni PC/servidor encendido en casa**.

## Caracteristicas Principales

- **100% gratuito y sin servidor local:** solo utiliza la cuota gratuita permanente de EMQX Cloud Serverless (`Spend Limit = $0`) y una Alexa-Hosted Skill privada en modo `Development`.
- **Bilingue automatico:** responde en español o inglés segun el idioma configurado en tu Echo (`es-US`, `es-MX`, `es-ES`, `en-US`).
- **Control ampliado (19 comandos):** volumen relativo con paso dinamico, volumen exacto en porcentaje, silencio/desilencio, multimedia completo (play/pausa, reproducir, pausar, siguiente, anterior, adelantar, retroceder), navegacion de Google TV (inicio, atras, recientes), apertura de apps populares por voz (+ busqueda dinamica entre apps instaladas), busqueda directa en YouTube, suspension de pantalla / menu de apagado y consulta de estado del TV.
- **Modo sesion continua y One-Shot:** permite abrir sesion (*"Alexa, abre control tele"*) para encadenar varios comandos sin repetir la invocacion, o enviar ordenes directas y Rutinas de Alexa.
- **Seguridad y resiliencia en Android TV 8–14:** MQTT sobre TLS (puerto `8883`), proteccion anti-replay (ventana maxima de 30 s), deduplicacion de `cmd_id`, reconexion exponencial con jitter, `ConnectivityManager.NetworkCallback`, reconexion al encender pantalla (`ACTION_SCREEN_ON`), inicio automatico (`BootReceiver`) y soporte Background Activity Launch (BAL) en Android 14.

---

## Arquitectura

```text
Amazon Echo (es-US / es-MX / es-ES / en-US)
        |
        v
Alexa-Hosted Skill (Python 3.8+ / AWS Lambda gratuita en modo Development)
        |  MQTT over TLS (puerto 8883, QoS 1)
        v
EMQX Cloud Serverless (plan gratuito, Spend Limit = $0)
   - panasonic/tv/command  (Alexa -> TV)
   - panasonic/tv/status   (TV -> Alexa, retained + LWT)
   - panasonic/tv/ack      (TV -> diagnostico CLI)
        |
        v
App Android TV nativa en Kotlin (SDK 34)
   - MqttForegroundService (Eclipse Paho MQTT v3 + MemoryPersistence)
   - AudioManager (volumen, mute, teclas multimedia)
   - TvControlAccessibilityService (sleep, menu apagado, inicio, atras, recientes)
   - AppCatalog & Intent Launcher (apertura de apps y busqueda en YouTube)
```

---

## Estructura del Repositorio

- `alexa-skill/`
  - `interactionModel.json`: modelo principal (`es-US`, invocacion `"control tele"`).
  - `models/es-US.json`, `models/es-MX.json`, `models/es-ES.json`, `models/en-US.json` (invocacion `"tv remote"`).
  - `lambda/requirements.txt`: `ask-sdk-core>=1.19.0`, `paho-mqtt>=2.0.0`.
  - `lambda/config.py`: credenciales del broker MQTT TLS.
  - `lambda/messages.py`: respuestas bilingues (`es` / `en`), compatible con Python 3.8+.
  - `lambda/mqtt_client.py`: cliente TLS Paho v2 (`CallbackAPIVersion.VERSION2`) con timeout acotado (< 3 s).
  - `lambda/lambda_function.py`: handlers de Alexa con sesion continua y One-Shot.
  - `tests/test_skill.py`: suite `pytest` de validacion de modelos y handlers.
- `android-tv-app/`
  - Proyecto Android / Gradle en Kotlin (`compileSdk = 34`, `targetSdk = 34`, `minSdk = 26`).
  - `mqtt.properties.example`: plantilla de credenciales (el archivo real `mqtt.properties` esta ignorado en `.gitignore`).
- `tools/`
  - `install_tv.ps1`: instalador ADB por Wi-Fi para Windows (evita el bloqueo de "Ajustes restringidos" de Android 12–14 y activa permisos automaticamente).
  - `test_mqtt_remote.py`: cliente CLI en Python para diagnosticar el flujo PC -> Broker -> TV antes de configurar Alexa.

---

## Comandos Soportados

| Categoria | Ejemplos en Español (`control tele`) | Ejemplos en Inglés (`tv remote`) | Accion MQTT (`action`) |
| --- | --- | --- | --- |
| Volumen relativo | *"sube el volumen"*, *"baja el volumen cinco puntos"* | *"turn up the volume"*, *"volume down five"* | `volume_up` / `volume_down` (`step`: 1..15) |
| Volumen exacto | *"pon el volumen al treinta por ciento"* | *"set volume to thirty percent"* | `volume_set` (`percent`: 0..100) |
| Silencio | *"silencia la tele"*, *"quita el silencio"* | *"mute the tv"*, *"unmute the tv"* | `mute` / `unmute` |
| Multimedia | *"pausa la tele"*, *"reproduce"*, *"pausar"*, *"siguiente video"*, *"video anterior"*, *"adelanta"*, *"retrocede"* | *"play pause"*, *"play"*, *"pause"*, *"next"*, *"previous"*, *"fast forward"*, *"rewind"* | `media_play_pause`, `media_play`, `media_pause`, `media_next`, `media_previous`, `media_fast_forward`, `media_rewind` |
| Navegacion | *"ve al inicio"*, *"vuelve atrás"*, *"apps recientes"* | *"go home"*, *"go back"*, *"recent apps"* | `go_home`, `go_back`, `open_recents` |
| Abrir apps | *"abre YouTube"*, *"abre Netflix"*, *"abre Prime Video"*, *"abre Disney Plus"*, *"abre Spotify"*, *"abre Max"*, *"abre Twitch"*, *"abre Ajustes"* | *"open YouTube"*, *"open Netflix"*, *"open Spotify"*, *"open Settings"* | `open_app` (`app`) |
| Buscar en YouTube | *"busca música relajante en youtube"* | *"search lo fi music on youtube"* | `search_youtube` (`query`) |
| Energia | *"apaga la tele"*, *"menú de apagado"* | *"turn off the tv"*, *"open power menu"* | `power_off` / `power_dialog` |
| Estado del TV | *"cómo está la tele"*, *"está conectada la tele"* | *"check tv status"*, *"is the tv on"* | Lee retained `panasonic/tv/status` |

---

## Requisitos Previos (solo para compilacion e instalacion inicial)

- **JDK 17 o 21** (por ejemplo el JBR incluido en Android Studio) y **Android SDK 34**.
- **Android Platform-Tools (`adb`)** disponible en el `PATH`.
- **Python 3.9+** (opcional, solo para el script de diagnostico `tools/test_mqtt_remote.py` y las pruebas automatizadas).
- PC y televisor conectados temporalmente a la misma red Wi-Fi durante la instalacion; despues la PC no necesita quedar encendida.

---

## Guia Paso a Paso de Instalacion

### Paso 1: Crear el broker MQTT gratuito en EMQX Cloud Serverless

1. Entra a la consola internacional en inglés: https://cloud-intl.emqx.com/console/ (o crea cuenta en https://accounts.emqx.com/signup).
2. Pulsa **New Deployment** -> selecciona **Serverless**.
3. Elige la region mas cercana (por ejemplo `us-east-1` o `eu-central-1`) y configura **Spend Limit = `$0`** (no requiere tarjeta de credito y evita cualquier cobro). Pulsa **Deploy** y espera a que el estado cambie a **Running**.
4. En **Overview**, copia el campo **Address** (ejemplo: `xxxxxxxx.ala.us-east-1.emqxsl.com`). El puerto TLS es **`8883`**.
5. En el menu izquierdo ve a **Access Control -> Authentication -> + Add**:
   - **Username:** `tv_alexa`
   - **Password:** elige una contraseña segura.
   - Pulsa **Confirm**.

> Nota: El codigo es compatible con cualquier broker MQTT TLS estandar en puerto `8883` (por ejemplo EMQX Cloud Serverless o `flespi.io`).

### Paso 2: Compilar el APK con tus credenciales

1. Copia la plantilla de credenciales (este archivo nunca se sube a Git):
   ```powershell
   Copy-Item android-tv-app\mqtt.properties.example android-tv-app\mqtt.properties
   ```
2. Edita `android-tv-app/mqtt.properties` con tus datos reales de EMQX:
   ```properties
   MQTT_HOST=TU_CLUSTER.ala.us-east-1.emqxsl.com
   MQTT_PORT=8883
   MQTT_USER=tv_alexa
   MQTT_PASS=TU_PASSWORD
   MQTT_TOPIC_PREFIX=panasonic/tv
   ```
3. Compila el APK:
   - **Windows (PowerShell):**
     ```powershell
     $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
     $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
     cd android-tv-app
     .\gradlew.bat assembleDebug
     cd ..
     ```
   - **Linux / macOS:**
     ```bash
     cd android-tv-app
     ./gradlew assembleDebug
     cd ..
     ```
   El APK compilado queda en `android-tv-app/app/build/outputs/apk/debug/app-debug.apk`.

### Paso 3: Instalar y conceder permisos en el Google TV / Android TV

1. En el televisor activa el modo desarrollador una unica vez:
   - **Ajustes -> Sistema -> Acerca de -> Compilacion del SO de Android TV**: pulsa **OK** 7 veces.
   - Ve a **Ajustes -> Sistema -> Opciones para desarrolladores** y activa **Depuracion por USB** y/o **Depuracion inalambrica**.
   - Anota la IP local del televisor (ejemplo: `192.168.1.50`).
2. Instala el APK via ADB desde la raiz del proyecto:
   - **Si tu TV usa Depuracion inalambrica (Android 11–14, puerto dinamico):**
     1. En el TV, dentro de **Depuracion inalambrica**, selecciona **Emparejar dispositivo con codigo de emparejamiento** (mostrara un puerto temporal y un codigo de 6 digitos).
     2. Empareja tu PC una sola vez:
        ```powershell
        adb pair 192.168.1.50:<PUERTO_EMPAREJAMIENTO> <CODIGO_6_DIGITOS>
        ```
     3. Instala pasando el puerto de conexion que muestra la pantalla principal de *Depuracion inalambrica*:
        ```powershell
        .\tools\install_tv.ps1 -TvIp 192.168.1.50 -Port <PUERTO_CONEXION>
        ```
   - **Si tu TV usa ADB TCP clasico (puerto 5555):**
     ```powershell
     .\tools\install_tv.ps1 -TvIp 192.168.1.50
     ```
3. El script instala el APK, desbloquea `ACCESS_RESTRICTED_SETTINGS` (evitando "Ajustes restringidos" en Android 12–14), concede `SYSTEM_ALERT_WINDOW` (BAL) y `POST_NOTIFICATIONS`, agrega la app a la lista blanca de bateria (Doze), habilita `TvControlAccessibilityService` y abre la app en pantalla.
4. En el televisor confirma:
   - **MQTT: Conectado (TLS)** en verde.
   - Los 4 permisos en **ACTIVO**.
   - Prueba los botones locales (**Probar Volumen +**, **Probar Abrir YouTube**, **Probar Apagar Pantalla**).
5. **Recomendacion de seguridad:** una vez confirmado el funcionamiento, desactiva *Depuracion inalambrica / USB* en el televisor.

### Paso 4: Probar PC -> EMQX -> TV antes de configurar Alexa

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r alexa-skill\lambda\requirements.txt
.\.venv\Scripts\python.exe tools\test_mqtt_remote.py status
.\.venv\Scripts\python.exe tools\test_mqtt_remote.py volume_up --step 2
```

Debes ver `[RX panasonic/tv/ack] ... "ok":true` y la barra de volumen en pantalla.

### Paso 5: Desplegar la Alexa-Hosted Skill (privada y gratuita)

1. Inicia sesion en https://developer.amazon.com/alexa/console/ask con la **misma cuenta de Amazon** de tu dispositivo Echo.
2. Pulsa **Create Skill**:
   - **Name:** `Control Tele` (o el nombre que prefieras)
   - **Primary locale:** elige el idioma de tu Echo (`Spanish (US)`, `Spanish (MX)`, `Spanish (ES)` o `English (US)`)
   - **Experience:** `Other` -> `Custom`
   - **Hosting:** `Alexa-hosted (Python)`
   - **Template:** `Start from Scratch` -> **Create Skill**.
3. **Importante para Echo bilingue o varios locales:** ve a **`Build -> Language Settings`** y agrega exactamente todos los idiomas que use tu Echo (por ejemplo `Spanish (US)`, `Spanish (MX)` y `English (US)`).
4. **Cargar modelos de voz:** para **cada idioma** habilitado, seleccionalo en el desplegable superior izquierdo -> **`Interaction Model -> JSON Editor`** -> pega el archivo correspondiente de `alexa-skill/models/` (`es-US.json`, `es-MX.json`, `es-ES.json` o `en-US.json`) -> **`Save`** -> **`Build skill`** (espera *"Full Build Successful"*).
5. **Subir el codigo Python (pestaña `Code`, carpeta `lambda/`):**
   - Reemplaza `lambda/requirements.txt` con `alexa-skill/lambda/requirements.txt`.
   - Crea dentro de `lambda/` los archivos `config.py`, `messages.py` y `mqtt_client.py` copiando el contenido desde `alexa-skill/lambda/`.
   - En `lambda/config.py`, reemplaza `DEFAULT_MQTT_HOST`, `DEFAULT_MQTT_USER` y `DEFAULT_MQTT_PASS` con tus credenciales reales de EMQX.
   - Reemplaza `lambda/lambda_function.py` con `alexa-skill/lambda/lambda_function.py`.
   - Pulsa **`Save`** y luego **`Deploy`**.
6. **Activar en tu Echo (sin publicar en la tienda):**
   - Ve a la pestaña **`Test`** y cambia *"Skill testing is enabled in:"* de **`Off`** a **`Development`**.
   - Prueba en el simulador escribiendo `abre control tele` y luego `sube el volumen`.
   - Comprueba en la app movil de **Alexa -> Mas -> Skills y juegos -> Tus skills -> Dev** que tu skill aparezca activa.

### Paso 6: Usar por voz y crear Rutinas opcionales

- **Sesion continua:** *"Alexa, abre control tele"* -> *"sube el volumen cinco puntos"* -> *"abre YouTube"* -> *"salir"*.
- **Comando directo:** *"Alexa, dile a control tele que baje el volumen"* / *"Alexa, ask tv remote to turn down the volume"*.
- **Rutinas (opcional, para omitir "control tele"):** en la app de Alexa ve a **Mas -> Rutinas -> (+)** -> disparador de voz *"Sube el volumen de la tele"* -> accion **Personalizada**: `dile a control tele que suba el volumen`.

---

## Limitaciones Conocidas

- **Encender el TV desde apagado profundo:** una app interna de Android TV no puede despertar el televisor cuando el sistema suspende la CPU/Wi-Fi. Si necesitas encendido garantizado desde apagado total, se requiere hardware externo en tu LAN (por ejemplo un emisor IR Wi-Fi compatible con Alexa o un microcontrolador ESP32 con Wake-on-LAN / IR).

---

## Pruebas Automatizadas

```powershell
# Suite Python (validacion de los 4 modelos JSON, handlers bilingues, Paho v2 TLS y CLI)
.\.venv\Scripts\python.exe -m pip install -r alexa-skill\lambda\requirements.txt pytest
.\.venv\Scripts\python.exe -m pytest -v alexa-skill\tests\ tools\tests\

# Suite Android TV (tests unitarios JUnit4, Android Lint y compilacion APK)
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
cd android-tv-app
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
```

---

## Solucion de Problemas

- **`Bad user name or password` al conectar a EMQX:** verifica que el usuario exista en **EMQX -> Access Control -> Authentication** y coincida exactamente con `mqtt.properties` y `lambda/config.py` (sin comillas ni espacios).
- **El simulador web mueve el TV pero el Echo fisico no reconoce la skill:**
  1. Verifica en la app de **Alexa -> Dispositivos -> tu Echo -> Configuracion -> Idioma** el locale exacto y confirma que ese mismo locale este agregado y compilado (**Build skill**) en Alexa Developer Console (`es-US` y `es-MX` son locales distintos).
  2. Confirma que tu skill aparece en la app de Alexa bajo **Mas -> Skills y juegos -> Tus skills -> Dev** (si no aparece, la cuenta o perfil de Amazon del Echo no coincide con Developer Console).
- **No abre apps en segundo plano en Android 12–14:** confirma en la pantalla de la app del TV que **Superposicion / abrir apps (BAL)** y **Accesibilidad** esten en `ACTIVO`.
- **Volumen con barra de sonido HDMI-ARC/eARC:** asegurate de tener activado **HDMI-CEC** en los ajustes del televisor.
