# android-control

[English](README.md) | [简体中文](README.zh-CN.md) | [日本語](README.ja.md) | [한국어](README.ko.md) | [Deutsch](README.de.md) | Português | [Español](README.es.md)

[![CI](https://github.com/shougao/android-control/actions/workflows/ci.yml/badge.svg)](https://github.com/shougao/android-control/actions/workflows/ci.yml) [![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

Controle celulares Android reais com um ESP32-S3: toque, teclado e capturas de tela por USB, com scripts enviados pelo seu servidor de testes.

![Arquitetura: um servidor de testes envia comandos a um ESP32-S3, que controla um celular Android por USB; o aplicativo auxiliar responde por HTTP](docs/assets/architecture.svg)

Usado em produção no Pixel 9. O projeto é voltado a testes automatizados e de regressão. Use apenas em celulares seus ou com autorização.

## Recursos

- O celular reconhece uma tela sensível ao toque e um teclado USB comuns. O controle não exige root, ADB nem serviço de acessibilidade.
- Toque, toque longo, deslizar, gestos com dois dedos, digitação, Início, Voltar, Recentes e capturas de tela.
- Os scripts são texto simples, com um comando por linha, enviados por Wi-Fi, serial USB ou Bluetooth LE. Todo comando recebe resposta.
- Cada placa passa seu SN ao celular por USB, e assim o servidor sabe qual placa controla qual celular.
- Um ID de execução associa cada captura de tela ao teste que a gerou.
- O aplicativo está em inglês, chinês, japonês e coreano.

## Nenhum acesso especial no celular

O controle por toque e teclas funciona assim que a placa é conectada:

- **Sem permissões:** não é preciso instalar nem autorizar nada no celular.
- **Sem serviço de acessibilidade e sem root:** as configurações e o sistema do celular não mudam.
- **Sem depender dos limites de gravação de tela:** o controle não grava nem lê a tela.
- **Igual em todos os aplicativos:** a entrada chega como toque e teclas USB comuns e, por isso, não depende das restrições de cada aplicativo, como os de bancos.

Há duas exceções. O aplicativo auxiliar, necessário apenas para o SN, o envio de capturas e o recebimento de imagens, pede acesso a USB, fotos e notificações. As capturas usam a função do próprio Android, portanto aplicativos que bloqueiam capturas, como muitos de bancos, continuam bloqueando.

## Como funciona

### Fluxo de chamadas

A placa executa o que o servidor manda. O aplicativo no celular informa qual placa está conectada e envia as capturas de tela.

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

### Fluxo em produção

Uma placa e um celular formam uma unidade de teste. O servidor repete este ciclo para cada unidade. A fila de tarefas e a verificação dos resultados ficam no seu servidor e não fazem parte deste repositório.

![Fluxo em produção](docs/assets/production-flow.svg)

## Requisitos

- Uma placa ESP32-S3 com 8 MB de flash e duas portas USB: USB-UART e USB nativa. A compilação está configurada para a Freenove ESP32-S3 WROOM Lite.
- Um celular com USB OTG. O aplicativo exige Android 10 ou mais recente.
- Dois cabos USB de dados, um deles compatível com OTG.
- Para compilar: PlatformIO, JDK 17 e Android SDK 36.

## Instalação

**1. Grave a placa**

Conecte a porta USB-UART ao computador. Os comandos são para macOS; no Linux, instale o PlatformIO com `pipx install platformio`.

```bash
brew install platformio
git clone https://github.com/shougao/android-control.git
cd android-control
pio run -d firmware --target upload
```

**2. Instale o aplicativo**

Conecte o celular ao computador com a depuração USB ativada:

```bash
cd android
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

**3. Conecte a placa ao celular**

Abra o aplicativo e permita fotos e notificações. Informe o endereço do servidor e toque em **Save**. Depois, conecte a porta USB nativa da placa ao celular e permita o acesso USB.

## Uso

**Verifique a placa e conecte ao Wi-Fi**

```console
$ pio device monitor -d firmware
ready 0.0.1
ping
ok ping
wifi_connect MyNetwork MyPassword
ok wifi_connect ssid=MyNetwork connecting=1
wifi connected ssid=MyNetwork ip=192.168.1.50 tcp=8765
```

Anote o endereço. Reserve-o no roteador para que não mude.

**Controle o celular**

```text
config 1080 2424
tap 540 1200
type hello
```

Digite no monitor. `config` define o tamanho da tela em pixels; o padrão é o do Pixel 9.

**Envie um script de um servidor**

```bash
nc 192.168.1.50 8765 < examples/smoke-test.txt
```

A placa responde a cada linha. Pressione Ctrl+C depois do último `ok`. O servidor precisa alcançar a placa, então mantenha os dois na mesma rede. Todos os comandos estão em [docs/protocol.md](docs/protocol.md).

**Envie uma imagem de teste ao celular**

```bash
curl -H "Content-Type: image/png" --data-binary @sample.png http://PHONE_ADDRESS:9010/upload
```

A imagem aparece em Fotos. O aplicativo mostra o endereço do celular.

Para receber heartbeats e capturas de tela, implemente os endpoints de [docs/server-api.md](docs/server-api.md).

## Configuração

| Opção | Padrão | Significado |
|---|---|---|
| Servidor de testes (no aplicativo) | vazio | Endereço para heartbeats e capturas. Se estiver vazio, nada é enviado |
| `config <w> <h>` | `1080 2424` | Tamanho da tela em pixels. Envie de novo depois que a placa reiniciar |
| `wifi_connect <ssid> <password>` | não definido | Fica salvo na placa e é usado depois de reiniciar |

## O que é alterado

- O aplicativo roda em segundo plano, inicia com o celular e mantém a CPU ativa. Ele envia um heartbeat cerca de uma vez por segundo.
- Só são enviadas as capturas feitas depois de um novo ID de execução. As capturas manuais ficam no celular.
- As imagens enviadas ao celular são salvas em `Pictures/AndroidControl` e apagadas após cerca de uma hora. Capturas de tela nunca são apagadas.
- A senha do Wi-Fi fica salva na placa sem criptografia.
- As portas 8765 (placa) e 9010 (celular) não têm senha, e o tráfego não é criptografado. Use uma rede de testes separada e nunca as exponha à internet.

## Solução de problemas

- **A placa não é encontrada na gravação:** use a porta USB-UART e um cabo de dados. No macOS, pode ser necessário o driver CH343.
- **`err ... usb_not_mounted`:** o celular não reconhece a placa. Desbloqueie o celular e confira se está usando a porta USB nativa e um cabo OTG.
- **Os toques caem no lugar errado:** envie `config` com o tamanho real da tela.
- **O SN está vazio nos heartbeats:** abra o aplicativo, conecte a placa de novo e permita o acesso USB.
- **Uma captura não foi enviada:** envie um novo `setuuid` antes de cada `screenshot` e confira a permissão de fotos.
- **Falta parte do texto:** `type` aceita apenas ASCII no layout de teclado americano.

## Como contribuir

Issues e pull requests são bem-vindos. Antes de enviar, execute:

```bash
pio run -d firmware
cd android && ./gradlew assembleDebug lintDebug
```

## Apoie

Se o android-control for útil para você, pode me pagar um café.

[![Ko-fi](https://img.shields.io/badge/Ko--fi-FF5E5B?logo=kofi&logoColor=white)](https://ko-fi.com/yamada219)

## Licença

[MIT](LICENSE)
