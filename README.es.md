# Parental OpControl

[English](README.md) · [Español](README.es.md)

Control parental autoalojado para familias: un panel web para los padres, un cliente de Windows y una aplicación de Android para los dispositivos de los niños, y Luna, una ayudante de estudio que los padres pueden supervisar. Todo está disponible en español y en inglés.

**Estado: beta. La aplicación de Android es experimental.** Las funciones pueden cambiar antes de la versión estable. Descarga la versión más reciente en [Releases](https://github.com/ziur-vela/parental-opcontrol/releases/latest).

![Panel para padres junto a la aplicación de Android](assets/media/hero.webp)

- **Tus datos se quedan en tu servidor.** Lo ejecutas con Docker en tu propia máquina.
- **Un solo conjunto de reglas para todos los dispositivos.** Los horarios, los límites y los bloqueos siguen al niño, no a la computadora.
- **Funciona sin conexión.** Los dispositivos recuerdan las últimas reglas que recibieron.
- **Construido con herramientas de IA** para la planeación, la arquitectura y el código, con cada cambio revisado y probado por una persona. Consulta los [Créditos](#créditos).

## Contenido

[Para padres](#para-padres) · [Para niños](#para-niños) · [Luna](#luna-la-ayudante-de-estudio) · [Dispositivos compatibles](#dispositivos-compatibles) · [Instalar](#instalar-en-tu-propio-servidor) · [Actualizar](#actualizar) · [Desarrollo](#desarrollo) · [Licencia](#licencia)

## Para padres

Inicio muestra cada dispositivo, el tiempo que queda hoy y las acciones más usadas: bloquear, desbloquear, dar tiempo extra, enviar un mensaje rápido y ver en vivo.

![Inicio](assets/screenshots/dashboard-home.webp)

| Permisos | Horario y límite diario |
|---|---|
| [![Permisos](assets/screenshots/dashboard-permissions.webp)](assets/screenshots/dashboard-permissions.webp) | [![Horario](assets/screenshots/dashboard-schedule.webp)](assets/screenshots/dashboard-schedule.webp) |
| Bloquea o permite aplicaciones y sitios con un clic, pon un límite de tiempo o permite algo por un rato. Las aplicaciones nuevas esperan tu decisión. | Bloqueos para dormir, hacer la tarea o cenar durante toda la semana, y un límite diario compartido por todos los dispositivos. |

| Actividad | Ubicación |
|---|---|
| [![Actividad](assets/screenshots/dashboard-activity.webp)](assets/screenshots/dashboard-activity.webp) | [![Ubicación](assets/screenshots/dashboard-location.webp)](assets/screenshots/dashboard-location.webp) |
| Tiempo de pantalla por día, semana y mes, las aplicaciones y los sitios más usados, y lo que se bloqueó. | Dónde está un teléfono Android, su recorrido de hoy y avisos cuando llega a un lugar guardado o sale de él. |

| Mensajes | Dispositivos |
|---|---|
| [![Mensajes](assets/screenshots/dashboard-messages.webp)](assets/screenshots/dashboard-messages.webp) | [![Dispositivos](assets/screenshots/dashboard-devices.webp)](assets/screenshots/dashboard-devices.webp) |
| Mensajes cortos entre padres e hijos, con estado de entregado y leído. | Estado en vivo, procesador, memoria, almacenamiento y batería. Un dispositivo quitado por error se puede restaurar durante 30 días. |

**También incluye**

- Vista en vivo de la pantalla o la cámara: la inicia un padre, dura 10 minutos como máximo, sin audio y sin grabar nada.
- Categorías de sitios que se actualizan solas, como contenido para adultos, apuestas y redes sociales. En Android también se pueden bloquear anuncios y rastreadores.
- Alertas por manipulación, límites, aplicaciones nuevas y dispositivos sin conexión, por correo, en el panel y como notificaciones del navegador.
- Otros padres con su propia cuenta y permisos, y autenticación de dos factores.

### En tu teléfono

El panel se adapta a la pantalla del teléfono y se puede agregar a la pantalla de inicio. Tiene un tema oscuro y uno [claro](assets/screenshots/dashboard-home-light.webp).

![El panel para padres en un teléfono](assets/screenshots/dashboard-phone.webp)

## Para niños

Los niños siempre pueden ver sus propias reglas: cuánto tiempo les queda, qué se bloquea después y por qué. El widget de Android agrega un reloj cuyo cielo cambia con la hora del día.

![Widget de Android, My OpControl y mensajes a los padres](assets/screenshots/android-kid.webp)

Cuando algo está bloqueado o se termina el tiempo, la pantalla lo explica con calma y ofrece una forma de pedir permiso. Las llamadas y los mensajes a los padres siguen funcionando mientras un teléfono Android está bloqueado.

![Pantallas de aplicación bloqueada, hora de dormir, concentración y límite diario en Android](assets/screenshots/android-screens.webp)

| My OpControl en Windows | Tema Moon gray |
|---|---|
| ![My OpControl en Windows](assets/screenshots/windows-kid-night.webp) | ![Tema Moon gray](assets/screenshots/windows-kid-gray.webp) |

## Luna, la ayudante de estudio

Luna responde preguntas de la escuela con explicaciones cortas y preguntas que guían. Es opcional y está apagada hasta que un padre la active.

![Luna en Android](assets/screenshots/android-luna.webp)

- Usa tu propia clave de IA. Cada pregunta y cada respuesta pasan por un filtro de seguridad antes de que el niño las vea.
- Los padres pueden leer cada chat, revisar los temas marcados, poner un límite diario de mensajes y pausar a Luna.
- Luna puede buscar en la web y muestra dónde encontró la respuesta.
- Los horarios y los bloqueos también aplican a Luna.

| Ajustes para cada niño | Revisar los chats |
|---|---|
| [![Ajustes de Luna](assets/screenshots/dashboard-luna.webp)](assets/screenshots/dashboard-luna.webp) | [![Revisión de chats de Luna](assets/screenshots/dashboard-luna-review.webp)](assets/screenshots/dashboard-luna-review.webp) |

| Fuentes de una respuesta | Buscando en la web |
|---|---|
| ![Fuentes](assets/screenshots/windows-luna-sources.webp) | ![Búsqueda web](assets/screenshots/windows-luna-search.webp) |

### Juega con Luna

**Moon Tower** convierte las sumas hasta 10 o 20 en un juego de construcción contra Luna. Está disponible en Windows. **Orbit** y **Crater Clash** son los siguientes en el plan.

| Moon Tower | Orbit (planeado) | Crater Clash (planeado) |
|---|---|---|
| ![Moon Tower](assets/screenshots/game-moon-tower.webp) | ![Diseño de Orbit](assets/screenshots/game-orbit.webp) | ![Diseño de Crater Clash](assets/screenshots/game-crater-clash.webp) |

## Video de demostración (5:45)

[<img src="assets/media/video-thumb.webp" alt="Ver la demostración en YouTube" width="560">](https://youtu.be/khIcOS5drO8)

El video está en inglés y se grabó con una versión anterior: muestra el diseño anterior del panel y no incluye Android.

## Dispositivos compatibles

| | Windows (beta) | Android (beta experimental) | Android TV (experimental, para expertos) |
|---|---|---|---|
| Versión | PC con Windows de 64 bits | Android 8.0 o posterior | Google TV o Android TV; no es para el usuario común |
| Tiempo de pantalla, horarios y bloqueos | Sí | Sí | Sí |
| Bloquear y limitar aplicaciones | Sí | Sí | Sí |
| Filtro de sitios web | Sí | Sí | Sí |
| Bloquear anuncios y rastreadores | Todavía no | Sí | Sí |
| Vista en vivo (iniciada por un padre) | Sí | Sí | Sí |
| Ubicación y lugares guardados | No | Sí | No |
| Luna | Sí, con juegos | Sí | No |
| Actualizaciones desde tu propio servidor | Sí | Sí | Sí |

> [!WARNING]
> **La aplicación de Android es experimental.** Solo se ha probado en dos teléfonos, y otras marcas y versiones de Android pueden comportarse de otra manera. Prueba los bloqueos antes de confiar en ellos y no la uses como única protección.

La aplicación de Android se instala desde tu propio servidor, no desde Google Play. No hace falta restablecer el teléfono. Sin restablecerlo, la aplicación es más difícil de quitar, pero no imposible; por eso también avisa a los padres cuando alguien lo intenta.

### Android TV: beta experimental, solo para expertos

La aplicación para Android TV es una beta experimental para usuarios expertos. Necesita una computadora con adb para instalarla y configurarla. No se puede evitar un restablecimiento de fábrica con el botón de la caja. El televisor tiene su propio límite diario y su pantalla de inicio se puede editar desde el panel. El televisor no tiene ubicación, cámara, mensajes ni Luna.

## Instalar en tu propio servidor

Necesitas una máquina Linux con Docker Engine y el complemento Docker Compose, un dominio y HTTPS (un proxy inverso o un túnel delante del puerto web).

1. Descarga `docker-compose.yml`, `.env.example` y `LICENSE` de la [última versión](https://github.com/ziur-vela/parental-opcontrol/releases/latest) en una carpeta como `/opt/stacks/opcontrol-parental`.
2. Copia `.env.example` a `.env` y completa:
   - `POSTGRES_PASSWORD`: una contraseña larga y aleatoria.
   - `UPDATER_SECRET`: ejecuta `openssl rand -hex 32`.
   - `STACK_DIR`: la ruta absoluta de esta carpeta.
   - `PUBLIC_BASE_URL`: la dirección que usarán las familias, por ejemplo `https://parental.example.com`.
3. Inícialo con `docker compose up -d`.
4. Lee el token de la primera configuración: `docker compose logs web | grep 'FIRST-RUN SETUP'`.
5. Abre `https://tu-direccion/setup`, ingresa el token y crea el primer administrador del servidor. Los datos de correo (SMTP) son opcionales.

La página de configuración desaparece después de crear el primer administrador. Las demás familias se unen por invitación desde Administración del servidor. El contenedor web no tiene acceso al socket de Docker; solo lo tiene el contenedor de actualizaciones.

### Agregar el dispositivo de un niño

1. En el panel, abre **Familia > Agregar dispositivo** y elige al niño y el tipo de dispositivo.
2. En una computadora, abre el enlace y ejecuta el instalador. En un teléfono, escanea el código QR, instala la aplicación y toca **Conectar este teléfono**.
3. En Android, sigue la lista de configuración de la aplicación. Activa **VPN siempre activada**, pero deja apagado **Bloquear conexiones sin VPN**, porque corta el internet del teléfono.

Si el teléfono usa Google Family Link, primero permite las **aplicaciones de fuentes desconocidas** para ese teléfono en la aplicación Family Link.

## Actualizar

**Servidor:** Administración del servidor > **Actualizaciones** busca versiones estables en GitHub cada seis horas. **Actualizar ahora** respalda la base de datos, descarga la imagen nueva por digest, reinicia el contenedor web y regresa a la versión anterior si la nueva no responde bien en tres minutos. La búsqueda en GitHub se puede desactivar en instalaciones sin conexión.

**Dispositivos:** los dispositivos Windows y Android se actualizan desde tu propio servidor. Usa **Actualizar ahora** en Familia > Dispositivos, o deja que lo revisen solos. Android puede pedir que confirmes la instalación.

## Desarrollo

| Proyecto | Propósito |
|---|---|
| `src/OpControl.Parental.Server` | ASP.NET Core 10, panel Blazor Server, API, hub SignalR para dispositivos, EF Core |
| `src/OpControl.Parental.Contracts` | Reglas compartidas, contratos de datos y nombres de métodos del hub |
| `src/OpControl.Parental.Client.Windows` | Servicio de Windows: registro, credenciales, reglas y estado sin conexión |
| `src/OpControl.Parental.Client.Windows.Helper` | Ventana de bloqueo y My OpControl en la sesión del niño |
| `src/OpControl.Parental.Luna` | Ventana de Luna y juegos en Windows |
| `src/OpControl.Parental.Setup` | Asistente de instalación para Windows |
| `src/OpControl.Parental.Localization` | Textos en inglés y español para el cliente y el instalador de Windows |
| `android` | Aplicación de Android (Kotlin, Jetpack Compose) |
| `tests/OpControl.Parental.Tests` | Pruebas del servidor, las reglas y el cliente |

```bash
dotnet restore
dotnet build
dotnet test
```

El servidor usa .NET 10. Los pasos para el instalador de Windows, Android y las migraciones de la base de datos están en [BUILDING.md](BUILDING.md) (en inglés). Las contribuciones son bienvenidas: consulta [CONTRIBUTING.md](CONTRIBUTING.md).

## Créditos

Parental OpControl fue diseñado, dirigido y probado por Ziur, y construido con ayuda de IA: diseño, planeación, código y revisión de código con **Claude** de Anthropic, y código escrito con **OpenCode**, el agente de programación con IA de código abierto, usando **DeepSeek V4.1 Flash** de DeepSeek. Cada cambio fue revisado y probado por una persona antes de publicarse.

Creado por Ziur · OpControl IT. Los componentes, las fuentes tipográficas y las fuentes de datos de terceros están en [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md). Las personas y los datos de las imágenes son ficticios.

## Licencia

Parental OpControl es gratis para uso personal y otros usos no comerciales bajo la [PolyForm Noncommercial License 1.0.0](LICENSE). Puedes usarlo, modificarlo y compartirlo con fines no comerciales, y debes conservar el aviso requerido:

`Required Notice: Copyright (c) 2026 Ziur / OpControl IT Solutions (https://opcontrol.net)`

El uso comercial (venderlo, ofrecerlo como servicio pagado o usarlo dentro de una empresa) requiere permiso por escrito de OpControl IT Solutions. Contacto: `hendry.ruiz@opcontrol.net`.

El proyecto podría pasar a una licencia de código abierto (AGPL-3.0) si recibe contribuciones. Al enviar una contribución aceptas que pueda distribuirse bajo esta licencia y bajo cualquier licencia futura elegida por el titular de los derechos, incluida AGPL-3.0. Consulta [CONTRIBUTING.md](CONTRIBUTING.md).
