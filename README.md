# Reproductor de música (Java + JavaFX)

Reproductor de música de escritorio con aspecto Material (inspirado en los reproductores de Android).
Reproduce tu música local y también la de **otros dispositivos de la red** (por ejemplo tu teléfono),
sin tener que copiarla al PC. Sigue sonando en segundo plano desde la bandeja del sistema.

---

## Contenido

1. [Características](#características)
2. [Requisitos](#requisitos)
3. [Ejecutar el proyecto](#ejecutar-el-proyecto)
4. [Generar la app nativa (.exe)](#generar-la-app-nativa-exe)
5. [Guía de uso](#guía-de-uso)
6. [Música de otros dispositivos (Wi-Fi / LAN)](#música-de-otros-dispositivos-wi-fi--lan)
7. [Dónde se guardan los datos](#dónde-se-guardan-los-datos)
8. [Estructura del proyecto](#estructura-del-proyecto)
9. [Solución de problemas](#solución-de-problemas)
10. [Limitaciones conocidas](#limitaciones-conocidas)

---

## Características

- **Biblioteca** con tus carpetas de música; las rutas se guardan y se vuelven a escanear al abrir el programa.
- **Búsqueda** instantánea por título, artista, álbum o nombre de archivo (sin distinguir mayúsculas ni tildes).
- **Listas de reproducción** propias y una lista **Favoritos** que siempre existe y no se puede eliminar.
- **Botón de modo cambiante**: en orden → repetir lista → repetir canción → aleatorio.
- **Mini reproductor flotante** que se abre desde el icono de la bandeja del sistema.
- **Dispositivos de la red**: detecta servidores DLNA/UPnP o conecta a un servidor HTTP, con **precarga** de
  canciones para evitar cortes y opción de **descargar toda la música** al PC.
- Portada, título, artista y álbum (cuando el archivo o el servidor los tienen).
- Atajos de teclado, arrastrar y soltar, avisos tipo Android y preferencias guardadas (volumen, modo, última vista).

Formatos de audio compatibles: **MP3, WAV, AAC, M4A y AIFF** (los que soporta JavaFX Media).

---

## Requisitos

| Componente | Versión |
|---|---|
| JDK | 21 o superior (probado con JDK 25) |
| Maven | 3.9 o superior (el que trae NetBeans sirve) |
| JavaFX | 21.0.5 (lo descarga Maven, no hay que instalarlo) |
| Sistema | Windows 10/11 (la bandeja del sistema y el `.exe` están pensados para Windows) |

La primera compilación necesita **internet** para que Maven descargue JavaFX y los plugins.

---

## Ejecutar el proyecto

### Desde NetBeans

1. Abre la carpeta `reproductor` como proyecto Maven.
2. En *Propiedades del proyecto → Run*, pon **Main Class** = `Launcher` (**no** `MusicPlayer`).
3. *Clean and Build* y luego *Run*.

> **¿Por qué `Launcher`?** Si la clase principal extiende `javafx.application.Application`, Java exige los
> módulos de JavaFX al arrancar y falla con *"JavaFX runtime components are missing"*. `Launcher` es una
> clase mínima que solo llama a `MusicPlayer.main`, y así funciona con JavaFX en el classpath.

### Desde la terminal

```bash
mvn javafx:run          # ejecutar
mvn clean package       # genera target/reproductor.jar (con todo incluido)
java -jar target/reproductor.jar
```

---

## Generar la app nativa (.exe)

El script `build-native.bat` compila el proyecto, junta todo en un solo JAR y crea una app de Windows con
`jpackage` (incluye su propio Java: funciona en equipos sin Java instalado).

```bat
build-native.bat              :: carpeta portable  -> target\native\Reproductor\Reproductor.exe
build-native.bat installer    :: instalador .exe   -> requiere WiX Toolset instalado
```

Variables que puedes ajustar al inicio del script:

| Variable | Qué es | Valor actual |
|---|---|---|
| `NB` | Carpeta donde descomprimiste NetBeans (la que contiene la carpeta `java`) | `C:\Users\Alzx\Downloads\netbeans` |
| `JDK` | Carpeta del JDK (debe tener `bin\jpackage.exe`) | `C:\Program Files\Java\jdk-25.0.4.1` |
| `APP_NAME` / `APP_VERSION` | Nombre y versión de la app | `Reproductor` / `1.0` |

Cómo funciona la búsqueda de herramientas:

- **Maven**: busca `%NB%\java\maven\bin\mvn.cmd`, luego `%NB%\netbeans\java\maven\bin\mvn.cmd` y, si no, usa `mvn` del PATH.
- **JDK**: usa `JDK`; si no existe prueba `JAVA_HOME` y luego `C:\Program Files\Java\jdk-*`.

Opcional: si pones un archivo `app.ico` junto al script, se usa como icono de la app.
Si lo abres con doble clic, al final espera una tecla para que alcances a leer los mensajes.

---

## Guía de uso

### Pantalla principal

A la **izquierda** está el reproductor (portada, título, artista, barra de progreso y controles) y a la
**derecha** la lista de canciones con el selector de vistas, la búsqueda y los botones de agregar.
El panel izquierdo tiene tamaño fijo: los botones no se mueven aunque el título de la canción sea largo
(se corta con «…» y se ve completo al pasar el mouse).

### Controles del reproductor

| Botón | Acción |
|---|---|
| ⏮ / ⏭ | Canción anterior / siguiente (el anterior reinicia la canción si ya pasaron 3 segundos) |
| ▶ / ❚❚ | Reproducir / pausar |
| Botón de modo (abajo a la izquierda) | Cambia el modo de reproducción en cada clic (ver abajo) |
| ★ | Agrega o quita la canción que suena de **Favoritos** (se rellena en dorado si ya está) |
| ＋ | Agrega la canción que suena a una lista de reproducción, o crea una nueva |
| Icono de volumen | Silenciar / activar sonido |

### Modos de reproducción

El botón cambiante muestra el icono del modo activo y recorre estos modos en orden:

| Icono | Modo | Qué hace |
|---|---|---|
| Dos flechas paralelas → | **En orden de lista** | Reproduce la lista y se detiene al final |
| Flecha circular | **Repetir lista** | Al terminar la última vuelve a la primera |
| Flecha circular con un 1 | **Repetir canción actual** | Repite la misma canción (el botón *Siguiente* sí avanza) |
| Dos flechas que se cruzan | **Aleatorio** | Elige canciones al azar sin repetir la que acaba de sonar; *Anterior* vuelve por el historial |

El modo se guarda y se recupera al abrir el programa.

### Biblioteca, carpetas y listas

- **＋ Agregar** → *Archivos…*, *Carpeta…* o *Administrar carpetas guardadas…*.
  También puedes **arrastrar** archivos o carpetas a la ventana.
- Las carpetas que agregas **se guardan** y se escanean solas cada vez que abres el programa (en segundo plano,
  hasta 8 niveles de subcarpetas). Si una carpeta no está disponible (disco desconectado) se conserva y aparece
  como «(no disponible)».
- **Selector de vista** (arriba a la izquierda): *Biblioteca*, *★ Favoritos*, tus listas y los dispositivos de la red.
- **Listas** (menú junto al selector): *Nueva lista…*, *Renombrar lista…*, *Eliminar lista…*.
  **Favoritos** no se puede renombrar ni eliminar, pero sí agregarle y quitarle canciones.
- Los nombres de lista no pueden repetirse, ni llamarse «Biblioteca», ni empezar con `@`.
- Eliminar una lista **no borra** las canciones del equipo.

### Clic derecho sobre canciones

(Funciona con selección múltiple: `Ctrl`+clic o `Shift`+clic.)

- **Reproducir** / **Reproducir a continuación**
- **Agregar a Favoritos** / **Quitar de Favoritos**
- **Agregar a una lista…** (ventana con tus listas y opción de crear una nueva)
- **Quitar de la biblioteca** o **de esta lista**
- **Abrir ubicación del archivo**
- En canciones de otro dispositivo: **Descargar a mi PC…**

### Búsqueda

Escribe en la barra superior de la lista; se filtra mientras escribes y puedes usar varias palabras
(todas deben aparecer). El contador muestra, por ejemplo, «12 de 340 canciones». `Ctrl+F` enfoca la barra y
`Esc` la limpia.

> Los artistas y álbumes de canciones locales solo se conocen después de que la canción haya sonado una vez;
> antes de eso la búsqueda se apoya en el nombre del archivo.

### Atajos de teclado

| Tecla | Acción |
|---|---|
| `Espacio` | Reproducir / pausar |
| `←` / `→` | Retroceder / adelantar 5 segundos |
| `Ctrl` + `←` / `→` | Canción anterior / siguiente |
| `Ctrl` + `↑` / `↓` | Subir / bajar volumen |
| `Ctrl` + `F` | Ir a la búsqueda |
| `Enter` / doble clic | Reproducir la canción seleccionada |
| `Supr` | Quitar la canción seleccionada de la vista actual |

Los atajos de reproducción no se activan mientras escribes en un cuadro de texto.

### Segundo plano, bandeja del sistema y mini reproductor

- Al cerrar la ventana con la **X**, el programa **sigue sonando** y queda en la bandeja del sistema
  (junto al reloj). La primera vez muestra un aviso. Si el icono no pudo instalarse, la X cierra el programa.
- **Clic izquierdo** en el icono → **mini reproductor flotante**: portada, título, barra de progreso,
  anterior / reproducir / siguiente y, debajo, el botón de modo, ★ favoritos y ＋ agregar a lista.
  Se cierra solo al hacer clic fuera o con `Esc`; el botón *Abrir* muestra la ventana completa.
- **Clic derecho** en el icono → menú con la canción actual, *Anterior*, *Reproducir/Pausar*, *Siguiente*,
  *Mostrar reproductor* y *Salir* (la única forma de cerrar el programa por completo).
- En Windows 11 el icono puede quedar oculto en la flecha «^» de la bandeja; arrástralo a la barra para fijarlo.

---

## Música de otros dispositivos (Wi-Fi / LAN)

Abre **📱 Dispositivos** (arriba a la derecha de la lista). El PC y el teléfono deben estar en la **misma red**.
El teléfono necesita un servidor que comparta su música; hay dos opciones:

### Opción A: servidor multimedia DLNA/UPnP (detección automática)

1. En el teléfono instala y activa una app de **servidor multimedia DLNA/UPnP** que comparta tu carpeta de música
   (hay varias gratuitas en Play Store).
2. En el reproductor pulsa **🔍 Buscar dispositivos** y haz clic en tu teléfono.
3. Explora sus carpetas (doble clic para entrar, **⬆ Subir** para volver).

### Opción B: servidor HTTP simple (por ejemplo con Termux)

En el teléfono, dentro de la carpeta de tu música:

```bash
pkg install python
termux-setup-storage
cd ~/storage/music
python -m http.server 8080
```

En el reproductor escribe la dirección del teléfono, por ejemplo `192.168.1.50:8080`, y pulsa **Conectar**.
(La IP del teléfono la ves en los ajustes de Wi-Fi.)

### Importar, reproducir y reconectar

- **Importar esta carpeta**: lee todas las canciones de esa carpeta y sus subcarpetas (hasta 20 000, 8 niveles)
  y las muestra como una vista nueva «📱 Nombre» en el selector. Elige una carpeta que tenga toda tu música;
  algunos servidores repiten las canciones en varias vistas (por artista, álbum…) y el programa evita duplicados
  pero tarda más en leerlas.
- El dispositivo queda **guardado**: al abrir el programa se vuelve a buscar en la red y recarga su música solo
  (verás «Conectado: …»). Para quitarlo usa **Listas → Olvidar dispositivo…**.
- En una vista de dispositivo funcionan la búsqueda, los modos de reproducción, el mini reproductor y la bandeja.

### Precarga (sin cortes)

Las canciones de otro dispositivo **no se reproducen en directo**: primero se descargan a una carpeta de caché
en el PC y se reproducen desde el disco, así una caída del Wi-Fi no las corta y se puede adelantar o retroceder
sin problemas.

- La primera canción tarda unos segundos en empezar («Cargando desde el dispositivo…»).
- Mientras suena una canción se precargan las **dos siguientes** de la cola (en modo aleatorio, la que sonará después).
- La caché se limpia sola: máximo **2 GB**, borrando lo más antiguo y sin tocar archivos de los últimos 30 minutos.
- Si la precarga falla, la canción se reproduce directo desde la red.

### Descargar toda la música al PC

Botón **⬇ Descargar a mi PC** en la ventana de dispositivos, o **Listas → Descargar todo a mi PC…** dentro de la
vista de un dispositivo, o clic derecho → *Descargar a mi PC…* sobre canciones concretas.

- Carpeta por defecto: `Música\Reproductor\<nombre del dispositivo>`; puedes elegir otra con *Cambiar carpeta…*.
- Los archivos se nombran `Artista - Título.ext`; los que ya existen se omiten y se puede detener en cualquier momento.
- Al terminar, la carpeta se **agrega sola a tus carpetas guardadas** y las canciones aparecen en la biblioteca.

### Detalles técnicos de la red

- **Descubrimiento**: mensajes SSDP (`M-SEARCH`) a `239.255.255.250:1900`, enviados por cada interfaz de red activa,
  buscando servidores multimedia y el servicio *ContentDirectory*.
- **Exploración**: petición SOAP `Browse` (`BrowseDirectChildren`) en páginas de 200 elementos; se leen título, artista,
  álbum y carátula del esquema DIDL-Lite.
- **Formatos**: solo se importan pistas cuyo tipo es `audio/mpeg`, `mp4/m4a`, `aac`, `wav` o `aiff`; las demás
  (FLAC, OGG…) se omiten y la ventana indica cuántas.
- **Servidor HTTP**: se lee el listado de carpetas de la página (enlaces `href`) y se siguen las subcarpetas.

---

## Dónde se guardan los datos

| Qué | Dónde |
|---|---|
| Carpetas de música | `%APPDATA%\Reproductor\carpetas.txt` (una ruta por línea) |
| Listas de reproducción y Favoritos | `%APPDATA%\Reproductor\listas.txt` (`@Nombre` y debajo las rutas) |
| Preferencias (volumen, modo, última vista) | `%APPDATA%\Reproductor\config.properties` |
| Dispositivos de red guardados | `%APPDATA%\Reproductor\fuentes.txt` |
| Caché de precarga | `%LOCALAPPDATA%\Reproductor\cache` |
| Descargas de dispositivos (por defecto) | `%USERPROFILE%\Music\Reproductor\<dispositivo>` |

En sistemas que no son Windows se usa `~/.reproductor`. Son archivos de texto: puedes respaldarlos o editarlos.
Para empezar de cero basta con borrar la carpeta `%APPDATA%\Reproductor`.

---

## Estructura del proyecto

```
reproductor/
├── pom.xml                  Maven: JavaFX 21.0.5, compilación Java 21, JAR único (plugin Shade)
├── build-native.bat         Genera la app nativa de Windows con jpackage
└── src/main/java/
    ├── Launcher.java        Punto de entrada (no extiende Application; ver "Ejecutar")
    ├── MusicPlayer.java     Aplicación principal: interfaz, biblioteca, listas, reproducción, persistencia
    ├── MiniFlyout.java      Mini reproductor flotante de la bandeja
    ├── TrayManager.java     Icono y menú de la bandeja del sistema
    ├── Icons.java           Iconos vectoriales (SVG) y botones con icono
    ├── PlaylistPicker.java  Ventana "Agregar a una lista" (elegir o crear)
    ├── RemoteDialog.java    Ventana "Dispositivos": buscar, explorar, importar, descargar
    ├── DownloadDialog.java  Ventana de descarga de música al PC
    ├── RemoteSources.java   Red: descubrimiento SSDP, UPnP/DLNA y servidores HTTP (sin JavaFX)
    └── RemoteCache.java     Red: precarga en caché y descargas a disco (sin JavaFX)
```

Notas de diseño:

- `RemoteSources` y `RemoteCache` no dependen de JavaFX, así que se pueden compilar y probar por separado.
- Las canciones locales y remotas comparten la misma clase `Track`; las remotas llevan una URL en lugar de un archivo.
- La reproducción mantiene una **cola** (copia de la lista que se estaba viendo al pulsar play), por lo que buscar o
  cambiar de vista mientras suena no altera lo que está sonando.
- Cada reproductor de audio ignora los avisos tardíos de reproductores ya descartados, para evitar saltos de canción.

---

## Solución de problemas

| Problema | Causa probable y solución |
|---|---|
| *«JavaFX runtime components are missing»* | Se está ejecutando `MusicPlayer` en lugar de `Launcher`. Cambia la *Main Class* a `Launcher`. |
| `build-native.bat`: «No encuentro Maven» | Edita `NB` para que apunte a la carpeta de NetBeans que contiene `java\maven\bin\mvn.cmd`, o instala Maven y agrégalo al PATH. |
| `build-native.bat`: «No encuentro jpackage» | Instala un JDK 17+ completo (no un JRE) o corrige la variable `JDK`. |
| El instalador falla | `build-native.bat installer` necesita **WiX Toolset** instalado. Sin él, usa la carpeta portable. |
| Maven falla al descargar | La primera compilación requiere internet. |
| No aparece el teléfono al buscar | Misma red Wi-Fi, servidor activo en el teléfono y, en Windows, aceptar el permiso del firewall para **redes privadas** la primera vez. Si sigue sin aparecer, usa la conexión manual con su IP. Algunas redes (invitados, repetidores) bloquean la comunicación entre dispositivos. |
| Una canción de la red no suena | Puede estar en un formato no compatible (FLAC/OGG) o el dispositivo se desconectó. |
| El icono de la bandeja no se ve | En Windows 11 está en la flecha «^»; arrástralo a la barra de tareas. |
| El botón ＋ no muestra listas | Aún no has creado ninguna: usa «Crear y agregar» en esa misma ventana. Favoritos siempre aparece. |
| Las teclas multimedia no funcionan | No están soportadas (requieren código nativo de Windows). |
| La lista no muestra artistas | Se aprenden al reproducir cada canción; antes se usa el nombre del archivo. |

---

## Limitaciones conocidas

- FLAC, OGG y WMA no se pueden reproducir (limitación de JavaFX Media).
- Las canciones de otros dispositivos no se pueden agregar a listas de reproducción ni a Favoritos; para eso,
  descárgalas al PC y se tratarán como canciones locales.
- Las teclas multimedia del teclado y los controles de medios de Windows no están integrados.
- La detección automática de dispositivos depende de que el servidor responda a SSDP; la conexión manual por
  dirección HTTP es la alternativa.
- El icono de bandeja, el mini reproductor y el empaquetado `.exe` están pensados para Windows.
