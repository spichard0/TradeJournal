# TradeJournal

Aplicación Android nativa para registrar operaciones de trading, consultar el rendimiento y visualizar resultados en un calendario.

## Proyecto
El proyecto Android está en la carpeta `TradeJournal/`.

- Kotlin + Jetpack Compose
- Room / SQLite para guardar las operaciones localmente
- Calendario con días positivos en verde y negativos en rojo
- Comentarios por operación, edición y eliminación
- Resumen de beneficio neto, win rate, ganancias y pérdidas

## Compilar
Abre `TradeJournal/` en Android Studio y ejecuta **Build > Build APK(s)**.

Requisitos: JDK 17 y Android SDK 35.

## Codemagic
El archivo `codemagic.yaml` contiene el flujo de compilación del APK de depuración.
