# TradeJournal

Aplicación Android nativa en Kotlin, Jetpack Compose y Room.

## TradeJournal 1.1

- Registro local de operaciones con Room/SQLite.
- Resumen, calendario e historial de operaciones.
- Exportación de todas las operaciones a un archivo JSON.
- Restauración de operaciones desde una copia JSON, con confirmación antes de reemplazar los datos.
- Para guardar una copia en Google Drive, selecciónalo como destino en el selector de archivos de Android. También puedes elegir almacenamiento local.

## Copias de seguridad

El archivo JSON contiene el identificador, fecha, activo, resultado y comentario de cada operación. Guarda copias periódicamente en Google Drive y/o en el teléfono. La exportación a Drive es manual; esta versión no realiza sincronización automática en segundo plano.

Al restaurar una copia, los registros actuales se reemplazan por los registros del archivo elegido. Haz una copia reciente antes de restaurar.

## Actualizaciones

El identificador de aplicación se mantiene como `com.saul.tradejournal`. La versión 1.1 utiliza `versionCode = 2`. Para instalar actualizaciones conservando datos, cada APK debe estar firmado con la misma clave que la versión instalada. No desinstales la versión instalada ni borres sus datos antes de verificar la firma de la actualización.

## Compilación

Requisitos: JDK 17, Android Gradle Plugin 8.7.3 y Android SDK 35.

Desde la carpeta `TradeJournal`:

```bash
gradle assembleDebug
```
