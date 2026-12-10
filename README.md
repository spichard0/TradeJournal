# TradeJournal

App Android (Kotlin + Jetpack Compose) para llevar el diario de tus operaciones de trading.

## Descargar
**APK más reciente:** https://github.com/spichard0/TradeJournal/releases/download/ultima-version/TradeJournal.apk

Cada vez que se sube un cambio a `main`, GitHub Actions compila el APK y lo publica ahí.

## Funciones (v2.0)
- **Registrar**: elige el par (XAUUSD, EURUSD, NAS100, BTCUSD u otro), escribe el monto y pulsa **Ganancia** o **Pérdida**.
- **Historial**: todas las operaciones agrupadas por día, con total diario, filtros por par y por origen (manual / MT5), edición y borrado.
- **Calendario**: cada día muestra su total en verde (ganancia) o rojo (pérdida) sin tener que tocarlo; arriba, el total del mes y los días verdes/rojos.
- **MT5**: carga tus trades cerrados de MetaTrader 5 con la cuenta de inversor (solo lectura), a través de [MetaApi](https://metaapi.cloud). Las operaciones no se duplican al volver a sincronizar.
- **Respaldo**: exporta/importa un JSON (compatible con las copias de la versión 1.x).

## Conectar MetaTrader 5
MT5 no ofrece una API pública para apps, por eso se usa MetaApi como puente:
1. Crea una cuenta en https://metaapi.cloud y genera un token (API access → Generate token).
2. En la pestaña **MT5** pega el token, tu número de cuenta, la contraseña de **inversor** y el servidor (tal como aparece en MT5).
3. Pulsa **Conectar y cargar trades**. La primera vez tarda 1–3 minutos.

La contraseña de inversor no se guarda en el teléfono; el token se guarda cifrado.
La opción "Apagar el servidor al terminar" apaga la cuenta en MetaApi tras sincronizar para gastar menos horas.

## Compilar en tu PC
Abre la carpeta `TradeJournal/` en Android Studio → Build → Build APK(s). Requiere JDK 17 y Android SDK 35.

La llave `TradeJournal/app/tradejournal.keystore` está incluida para que todos los APK tengan la misma firma
y se puedan instalar encima sin perder datos. Si algún día publicas en Play Store, crea una llave privada propia.
