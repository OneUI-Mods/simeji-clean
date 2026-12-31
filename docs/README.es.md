# Simeji Clean

[日本語](../README.md) | [English](../README.en.md) | [한국어](README.ko.md) | [简体中文](README.zh-CN.md) | [繁體中文](README.zh-TW.md) | [Русский](README.ru.md) | [Português (Brasil)](README.pt-BR.md) | [Bahasa Indonesia](README.id.md) | [Türkçe](README.tr.md) | **Español**

Simeji Clean es un módulo Xposed que oculta los avisos promocionales automáticos (como el minijuego de conversión) al abrir el teclado y también oculta el panel publicitario que Simeji muestra en la búsqueda de Google Play Store.

Las teclas normales, los temas, las sugerencias de conversión y los paneles de emojis, stickers y kaomoji abiertos manualmente siguen funcionando con normalidad.

Android 12 o posterior (`minSdk 31`) · Destino Android 16 (`targetSdk 36`) · `arm64-v8a`

## Funciones

- Usa el interruptor **Ocultar promociones** para activar o desactivar el filtrado. Vector guarda la configuración y Simeji la aplica automáticamente incluso con Simeji Clean cerrado.
- **Pausar el aprendizaje en la escritura privada y para otros usuarios** — Se activa de forma predeterminada y funciona independientemente del filtro de anuncios. En los campos que solicitan desactivar el aprendizaje y en los perfiles distintos del usuario 0, como Carpeta Segura y el perfil de trabajo, Simeji detiene el aprendizaje, el registro del historial y la conversión en la nube. La conversión local sigue disponible.
- La tarjeta de estado muestra mediante un icono y un mensaje si el módulo está listo, si se bloqueó un anuncio, si el hook no está confirmado, si la versión de Simeji no es compatible o si la protección contra cierres está activa.
- **Recargar Simeji** reinicia únicamente Simeji. Si Simeji era el teclado activo, vuelve a quedar activo tras el reinicio; si había otro teclado seleccionado, se conserva esa selección.
- Todas las pantallas comparten un esquema de colores Material 3 que sigue el modo claro u oscuro del sistema. En dispositivos compatibles, activa **Material You** en la app para aplicar colores dinámicos basados en el fondo de pantalla; si está desactivado o no es compatible, se usa el tema azul estándar.
- La vista a pantalla completa **Licencias de código abierto** (`LicensesActivity`) reúne el texto completo de la licencia MIT de la app y las licencias de las bibliotecas incluidas y referenciadas, con búsqueda por nombre, licencia o ID y copia del texto y atribuciones.

## Idiomas compatibles

Tanto la interfaz de la aplicación como el README admiten **10 idiomas**:

- Japonés, inglés, coreano, chino simplificado, chino tradicional, ruso, portugués (Brasil), indonesio, turco y español

De forma predeterminada utiliza el idioma del sistema. En Android 13 o posterior es compatible con los ajustes de **Idiomas de las aplicaciones** del sistema (`localeConfig`) y permite abrirlos directamente desde la app.

## Requisitos

- Un dispositivo Arm de 64 bits (`arm64-v8a`) con Android 12 o posterior (`minSdk 31`; destino Android 16 / `targetSdk 36`).
- Un framework como Vector compatible con modern libxposed API 102. La API heredada 82 no es compatible.
- Simeji (`com.adamrocker.android.input.simeji`). El análisis en dispositivo se realizó sobre la versión 23.7 (`versionCode 968`); las [notas iniciales de pruebas en dispositivo](testing.md) corresponden a la 23.6.1 (`versionCode 966`).

Instalar únicamente el APK en un dispositivo estándar sin root no es suficiente. El acceso root (`su`) solicitado al inicio se utiliza únicamente para el botón de recarga; los ajustes y hooks siguen funcionando si lo rechazas.

## Instalación

1. Instala el APK firmado desde [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) o [GitHub Releases](https://github.com/OneUI-Mods/simeji-clean/releases) y **abre Simeji Clean una vez**.
2. Activa Simeji Clean en Vector y selecciona **solo Simeji** en su alcance. No es necesario añadir Play Store, SystemUI, Sistema Android ni otras apps de entrada.
3. Recarga Simeji y abre la búsqueda de Play Store. No hace falta reiniciar el dispositivo ni hacer un reinicio rápido.
4. Revisa la tarjeta de estado en Simeji Clean y comprueba que el panel blanco de anuncios ya no aparece sobre el teclado.

Tras instalar o actualizar el módulo, abre Simeji Clean para consultar el estado del módulo que se ejecuta en Simeji. Puedes comprobarlo sin abrir el teclado.

## Migración desde v0.2.0

A partir de v0.2.1, el ID de la aplicación vuelve a ser `net.ryuya_dev.simejiclean`, igual que en la serie v0.1.x. La nueva versión se instala aparte de v0.2.0, por lo que deberás configurarla de nuevo:

1. Desactiva v0.2.0 (`dev.ryuya.simejiclean`) en Vector.
2. Instala y abre el nuevo APK, luego activa la nueva versión en Vector dejando solo Simeji en el alcance.
3. Recarga Simeji y, tras confirmar que funciona correctamente, desinstala la versión anterior.

## Desactivación y recuperación

Desactiva ambos interruptores para detener las dos funciones. También puedes deshabilitar el módulo en Vector y recargar Simeji. El módulo no modifica particiones del sistema, el APK de Simeji ni la configuración publicitaria existente.

La protección contra cierres (`StartupGuard`) comprueba el proceso anterior, los tiempos, el motivo de salida y la importancia para detectar cierres Java o nativos durante la inicialización o ejecución de los hooks. Tres cierres consecutivos en un corto periodo pausan los hooks en el siguiente inicio. Las detenciones forzadas normales y los fallos controlados de análisis en versiones no compatibles no se contabilizan. Esta protección no puede garantizar la prevención de todos los bucles de arranque del sistema.

Actualizar Simeji Clean o Simeji restablece automáticamente la protección. Para reanudar manualmente, toca **Restablecer protección contra cierres** en la app y recarga Simeji.

## Compatibilidad, limitaciones y privacidad

- **Análisis dinámico** — `PopupDiscovery` utiliza dexlib2 (`org.smali:dexlib2:2.5.2`) para identificar los objetivos de hook en el APK de Simeji mediante referencias de diseño, tipos, patrones de código y relaciones de llamada. Reutiliza la caché para el mismo APK y repite el análisis tras una actualización.
- **Compatibilidad** — La protección comienza al cargar los ajustes e instalar los hooks. Si una actualización de Simeji cambia una función opcional, como el historial de símbolos o la conversión en la nube, esa función podría seguir actuando como de costumbre.
- **Inicio** — El almacenamiento cifrado del dispositivo (DE) mantiene disponibles los ajustes y el estado de `ConfigStorage`, la caché de `PopupDiscovery` y el estado de `StartupGuard` antes del primer desbloqueo tras reiniciar (Direct Boot).
- **Alcance de proceso** — Los hooks solo se ejecutan en el proceso principal de teclado (IME) de Simeji y se desacoplan de inmediato de procesos auxiliares no IME y paquetes ajenos.
- **Privacidad** — El módulo identifica Play Store por el nombre del paquete y la entrada privada por las marcas del IME y el usuario. No registra textos ni sugerencias. Omite las solicitudes de conversión en la nube compatibles sin filtrar todo el tráfico ni solicitar permisos de red.

## Desarrollo y licencia

**0.2.19** (`versionCode 27`) — Se corrigió un error que dejaba el hook sin confirmar hasta que se abría el teclado.

El APK de lanzamiento apunta únicamente a la ABI `arm64-v8a` y utiliza R8 para reducir código y recursos. La compilación emplea `localeFilters` para conservar solo los 10 idiomas compatibles (`en`, `ja`, `ko`, `b+zh+Hans`, `b+zh+Hant`, `ru`, `pt-rBR`, `in`, `tr`, `es`) y excluye metadatos innecesarios, reduciendo el tamaño del APK y el uso de memoria DEX en el proceso de Simeji.

Simeji Clean se publica bajo la [MIT License](../LICENSE). Las claves de firma y los APK de terceros no se incluyen en el repositorio.

[Desarrollo y análisis](development.md) · [Entorno de compilación](build-environment.md) · [Empaquetado de lanzamientos firmados](releasing.md)

## Apoya el desarrollo

Si este proyecto te resulta útil, puedes apoyar mi trabajo a través de [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Apoya el desarrollo](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
