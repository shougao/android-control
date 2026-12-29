# android-control

[English](README.md) | [简体中文](README.zh-CN.md) | [日本語](README.ja.md) | [한국어](README.ko.md) | [Deutsch](README.de.md) | [Português](README.pt-BR.md) | Español

[![CI](https://github.com/shougao/android-control/actions/workflows/ci.yml/badge.svg)](https://github.com/shougao/android-control/actions/workflows/ci.yml) [![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

Controla teléfonos Android reales con un ESP32-S3: toques, teclado y capturas por USB, con scripts enviados desde tu servidor de pruebas.

![Arquitectura: un servidor de pruebas envía comandos a un ESP32-S3, que controla un teléfono Android por USB; la aplicación complementaria responde por HTTP](docs/assets/architecture.svg)

Se usa en producción con el Pixel 9. Está pensado para pruebas automatizadas y de regresión. Úsalo solo con teléfonos propios o con autorización.

## Funciones

- El teléfono reconoce una pantalla táctil y un teclado USB estándar. El control no necesita root, ADB ni servicio de accesibilidad.
- Toque, pulsación larga, deslizamiento, gestos con dos dedos, texto, Inicio, Atrás, Recientes y capturas de pantalla.
- Los scripts son texto sin formato, con un comando por línea, y se envían por Wi-Fi, USB serie o Bluetooth LE. Cada comando recibe respuesta.
- Cada placa pasa su SN al teléfono por USB, así tu servidor sabe qué placa controla qué teléfono.
- Un ID de ejecución asocia cada captura con la prueba que la hizo.
- La aplicación está en inglés, chino, japonés y coreano.

## Sin accesos especiales en el teléfono

El control por toques y teclas funciona en cuanto conectas la placa:

- **Sin permisos:** no hay que instalar ni autorizar nada en el teléfono.
- **Sin servicio de accesibilidad y sin root:** los ajustes y el sistema del teléfono no cambian.
- **Sin depender de los límites de grabación de pantalla:** el control no graba ni lee la pantalla.
- **Igual en todas las aplicaciones:** la entrada llega como toques y teclas USB normales, así que no depende de las restricciones de cada aplicación, por ejemplo las bancarias.

Hay dos excepciones. La aplicación complementaria, necesaria solo para el SN, la subida de capturas y la recepción de imágenes, pide acceso a USB, fotos y notificaciones. Las capturas usan la función propia de Android, así que las aplicaciones que las bloquean, como muchas bancarias, las siguen bloqueando.

## Cómo funciona

### Flujo de llamadas

La placa ejecuta lo que indica el servidor. La aplicación del teléfono informa de qué placa está conectada y sube las capturas.

```mermaid
sequenceDiagram
    participant S as Test server
    participant E as ESP32-S3
    participant P as Android phone
    participant A as Companion app
    A->>S: POST /api/devices/heartbeat (SN, phone address)
    S->>E: TCP: config 1080 2424
    E-->>S: ok config
    S->>E: tap / swipe / type
    E->>P: USB touch and key reports
    E-->>S: ok, or err with a reason
    S->>E: setuuid run-0001
    E-->>S: ok setuuid
    S->>E: screenshot
    E->>P: Volume Down + Power
    P->>A: New screenshot in Photos
    A->>E: USB: read run ID
    E-->>A: run-0001
    A->>S: POST /api/screenshots (run-0001, image)
    A->>S: POST /api/events (upload_success)
```

### Flujo en producción

Una placa y un teléfono forman una unidad de prueba. El servidor repite este ciclo con cada unidad. La cola de tareas y la comprobación de resultados corresponden a tu servidor y no forman parte de este repositorio.

![Flujo en producción](docs/assets/production-flow.svg)

## Requisitos

- Una placa ESP32-S3 con 8 MB de flash y dos puertos USB: USB-UART y USB nativo. La compilación está configurada para la Freenove ESP32-S3 WROOM Lite.
- Un teléfono con USB OTG. La aplicación necesita Android 10 o posterior.
- Dos cables USB de datos, uno de ellos compatible con OTG.
- Para compilar: PlatformIO, JDK 17 y Android SDK 36.

## Instalación

**1. Graba la placa**

Conecta el puerto USB-UART al ordenador. Los comandos son para macOS; en Linux, instala PlatformIO con `pipx install platformio`.

```bash
brew install platformio
git clone https://github.com/shougao/android-control.git
cd android-control
pio run -d firmware --target upload
```

**2. Instala la aplicación**

Conecta el teléfono al ordenador con la depuración USB activada:

```bash
cd android
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

**3. Conecta la placa al teléfono**

Abre la aplicación y permite fotos y notificaciones. Escribe la dirección del servidor y pulsa **Save**. Después conecta el puerto USB nativo de la placa al teléfono y permite el acceso USB.

## Uso

**Comprueba la placa y conéctala al Wi-Fi**

```console
$ pio device monitor -d firmware
ready 0.0.1
ping
ok ping
wifi_connect MyNetwork MyPassword
ok wifi_connect ssid=MyNetwork connecting=1
wifi connected ssid=MyNetwork ip=192.168.1.50 tcp=8765
```

Anota la dirección. Resérvala en el router para que no cambie.

**Controla el teléfono**

```text
config 1080 2424
tap 540 1200
type hello
```

Escríbelo en el monitor. `config` fija el tamaño de la pantalla en píxeles; el valor predeterminado es el del Pixel 9.

**Envía un script desde un servidor**

```bash
nc 192.168.1.50 8765 < examples/smoke-test.txt
```

La placa responde a cada línea. Pulsa Ctrl+C después del último `ok`. El servidor debe poder acceder a la placa, así que mantenlos en la misma red. Todos los comandos están en [docs/protocol.md](docs/protocol.md).

**Envía una imagen de prueba al teléfono**

```bash
curl -H "Content-Type: image/png" --data-binary @sample.png http://PHONE_ADDRESS:9010/upload
```

La imagen aparece en Fotos. La aplicación muestra la dirección del teléfono.

Para recibir heartbeats y capturas, implementa los endpoints de [docs/server-api.md](docs/server-api.md).

## Configuración

| Opción | Predeterminado | Significado |
|---|---|---|
| Servidor de pruebas (en la aplicación) | vacío | Dirección para heartbeats y capturas. Si está vacía, no se envía nada |
| `config <w> <h>` | `1080 2424` | Tamaño de la pantalla en píxeles. Vuelve a enviarlo cuando la placa se reinicie |
| `wifi_connect <ssid> <password>` | sin definir | Se guarda en la placa y se usa tras reiniciar |

## Qué modifica

- La aplicación se ejecuta en segundo plano, arranca con el teléfono y mantiene activa la CPU. Envía un heartbeat aproximadamente cada segundo.
- Solo sube las capturas hechas después de un nuevo ID de ejecución. Las capturas manuales se quedan en el teléfono.
- Las imágenes enviadas al teléfono se guardan en `Pictures/AndroidControl` y se borran al cabo de una hora aproximadamente. Las capturas nunca se borran.
- La contraseña del Wi-Fi se guarda sin cifrar en la placa.
- Los puertos 8765 (placa) y 9010 (teléfono) no tienen contraseña y el tráfico no va cifrado. Usa una red de pruebas aparte y nunca los expongas a internet.

## Solución de problemas

- **No se encuentra la placa al grabar:** usa el puerto USB-UART y un cable de datos. En macOS puede hacer falta el controlador CH343.
- **`err ... usb_not_mounted`:** el teléfono no reconoce la placa. Desbloquéalo y comprueba que usas el puerto USB nativo y un cable OTG.
- **Los toques caen en otro sitio:** envía `config` con el tamaño real de la pantalla.
- **El SN aparece vacío en los heartbeats:** abre la aplicación, vuelve a conectar la placa y permite el acceso USB.
- **Una captura no se sube:** envía un nuevo `setuuid` antes de cada `screenshot` y revisa el permiso de fotos.
- **Falta parte del texto:** `type` solo admite ASCII con distribución de teclado estadounidense.

## Contribuir

Los issues y pull requests son bienvenidos. Antes de enviar uno, ejecuta:

```bash
pio run -d firmware
cd android && ./gradlew assembleDebug lintDebug
```

## Apoyo

Si android-control te resulta útil, puedes invitarme a un café.

[![Ko-fi](https://img.shields.io/badge/Ko--fi-FF5E5B?logo=kofi&logoColor=white)](https://ko-fi.com/yamada219)

## Licencia

[MIT](LICENSE)
