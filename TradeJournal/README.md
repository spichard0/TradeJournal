# TradeJournal (Android)

Aplicación nativa Android en Kotlin + Jetpack Compose + Room (SQLite).

## Abrir y compilar
1. Abre la carpeta `TradeJournal` desde Android Studio.
2. Acepta la sincronización de Gradle y deja que descargue las dependencias.
3. Ejecuta en un dispositivo/emulador o usa **Build > Build APK(s)**.

Requisitos: Android Studio reciente, JDK 17 y conexión a Internet en la primera sincronización.
Min SDK: Android 8.0 (API 26).

## Datos
Las operaciones se guardan localmente en `trade_journal.db` mediante Room. Desinstalar la app puede borrar los datos locales.

## Registrar resultados
Usa importes positivos para ganancias y negativos para pérdidas. Los resultados iguales a cero cuentan en el total, pero no como ganadoras ni perdedoras.

## Moneda
La versión inicial muestra los importes en USD ($), sin conversión de divisas.
