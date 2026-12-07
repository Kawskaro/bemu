# Bemu

App Android para dividir boletas y llevar los gastos compartidos de un grupo. Está construida a partir de *Especificación funcional: app para dividir boletas y llevar gastos compartidos* (4 de diciembre de 2026).

**Stack:** Kotlin, Jetpack Compose (Material 3), ML Kit Text Recognition (el OCR corre en el dispositivo), kotlinx.serialization para guardar los datos en un JSON local, Navigation Compose y Firebase opcional (Auth anónimo, Firestore y Hosting). AGP 9.5.3 · Gradle 9.9.3 · compileSdk 37.2 · minSdk 26.

## Abrir y ejecutar

1. En Android Studio: **File → Open** y elige la carpeta del proyecto (`BoletaJusta`).
2. Espera a que termine la sincronización de Gradle y ejecuta la configuración `app`.
3. Para probarla sin cámara: **Dividir una cuenta → Probar con una boleta de ejemplo**. El ejemplo trae a propósito un Pisco sour leído como $85.000 en vez de $8.500 para mostrar cómo se detecta el descuadre.

Para compilar y correr las pruebas desde la terminal:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

Las pruebas de pantalla corren en un emulador o teléfono conectado. **Borran los datos de la app en ese dispositivo.**

```powershell
.\gradlew.bat connectedDebugAndroidTest
```

Cubren la boleta de ejemplo (descuadre, corrección del precio y reparto exacto), el ingreso a mano sin total impreso y el flujo de grupo (gasto rápido, pago anotado, cierre de mes y gasto protegido). Están en `app/src/androidTest/`.


## Firebase (plan gratuito Spark, sin tarjeta)

**Proyecto conectado:** `bemu-e5c79` (plan Spark, Firestore en `southamerica-west1`, enlaces en https://bemu-e5c79.web.app).

`app/google-services.json` **no está en el repositorio** (identifica el proyecto y el repositorio es público). En un computador nuevo, con acceso al proyecto, descárgalo así:

```powershell
firebase login
firebase apps:sdkconfig ANDROID --project bemu-e5c79 --out app\google-services.json
```

La nube es opcional. **Sin `app/google-services.json` la app funciona igual, solo en el teléfono.** Con ese archivo se activan:

- **Grupos en la nube:** "Compartir grupo" (pestaña Miembros) lo sube y muestra un código; los demás entran con "Mis grupos → Unirse con un código" y marcan "Soy yo". Los cambios se sincronizan entre teléfonos y, sin señal, se envían al volver.
- **Enlace web de una boleta:** en el resultado, "Crear enlace web" publica una página que se abre en cualquier navegador. Se puede revocar.
- **Sesión anónima:** nadie crea cuenta ni contraseña.

### Conectar tu proyecto (una vez)

1. En [console.firebase.google.com](https://console.firebase.google.com) crea un proyecto. Queda en el plan **Spark** (gratis, no pide tarjeta).
2. **Agregar app → Android**, con el paquete `cl.bemu`. Descarga `google-services.json` y déjalo en `app/`.
3. **Authentication → Método de acceso → Anónimo → Habilitar.**
4. **Firestore Database → Crear base de datos** en modo producción. Para Chile conviene la región `southamerica-west1` (Santiago).
5. Publica las reglas de seguridad y la página web (desde la carpeta `firebase/`):

```powershell
cd firebase
firebase login
firebase use --add
firebase deploy --only firestore:rules,hosting
```

Los enlaces quedan como `https://<tu-proyecto>.web.app/s/<id>`.

La herramienta `firebase` se instala con `npm install -g firebase-tools`, o se descarga como ejecutable desde https://firebase.tools/bin/win/latest (el script `firebase/emuladores.ps1` la busca en `%USERPROFILE%\tools\firebase\firebase.exe`).

### Probar sin cuenta (emuladores locales)

```powershell
powershell -ExecutionPolicy Bypass -File firebase\emuladores.ps1
adb reverse tcp:9099 tcp:9099; adb reverse tcp:8080 tcp:8080; adb reverse tcp:5000 tcp:5000
.\gradlew.bat installDebug '-PfirebaseEmulator=127.0.0.1'
```

Usa un proyecto de prueba `demo-bemu` que no toca la nube. `adb reverse` evita que el firewall de Windows bloquee al emulador de Android. Panel de los emuladores: http://127.0.0.1:4000.

### Cómo se guarda y quién puede ver qué (`firebase/firestore.rules`)

| Ruta | Contenido | Acceso |
|---|---|---|
| `groups/{código}` | Grupo (JSON) y `memberUids` | Solo sus miembros. Quien conoce el código puede agregarse a sí mismo, y nada más |
| `groups/{código}/expenses, rules, payments, audit` | Un documento por gasto, regla, pago o evento | Solo miembros |
| `shares/{id}` | Resultado de una boleta (nombres temporales y montos) | Lectura pública mientras no esté revocado; solo su autor lo cambia |

Límites conocidos: la protección de meses cerrados se aplica en la app, no en las reglas del servidor; si dos personas editan el mismo gasto a la vez, gana el último cambio.

### Clave de API restringida

En Google Cloud → APIs y servicios → Credenciales, la **Android key** solo funciona:

- desde apps Android con el paquete `cl.bemu` y una huella SHA-1 autorizada, y
- con 4 APIs: Cloud Firestore, Identity Toolkit, Token Service y Firebase Installations.

La **Browser key** es la que usa la página web de los enlaces; no tiene restricción de app.

**Antes de publicar en Google Play**, agrega a la Android key la SHA-1 de la firma de publicación (y la de "Firma de apps de Google Play", si la usas). Si no, la versión publicada no podrá conectarse a Firebase. La SHA-1 de una firma se obtiene con:

```powershell
keytool -J-Duser.language=en -list -v -keystore <archivo.jks> -alias <alias>
```

(`-J-Duser.language=en` evita un error de `keytool` cuando Windows está en español.)

## Qué cubre de la especificación

| Requisito | Estado |
|---|---|
| P0 Captura con cámara, galería o “Compartir” desde otra app | ✓ |
| P0 OCR editable: líneas, cantidad, precio, descuentos, total y lecturas dudosas marcadas | ✓ (ML Kit + parser para boletas chilenas) |
| P0 Conciliación: si el total no cuadra, no se puede seguir y se marcan las líneas sospechosas | ✓ |
| P0 Modo invitado con nombres temporales, sin registro | ✓ |
| P0 Asignación por línea (todos, personas, unidades o partes); quién pagó se registra aparte, con pago mixto | ✓ |
| P0 Cálculo auditable: descuentos, propina y servicio según consumo; mayor residuo en pesos enteros | ✓ |
| P0 Enlace web del resultado | ✓ Con Firebase: página pública revocable. Sin Firebase: resumen en texto o página HTML como archivo. |
| P1 Grupo persistente, historial y cierre mensual con pagos total, parcial o pendiente | ✓ |
| P1 Reglas por categoría con vigencia y aplicación en bloque con vista previa; meses cerrados y gastos liquidados protegidos | ✓ |
| P1 Invitado que reclama su identidad | ✓ En grupos en la nube, cada persona marca "Soy yo" y queda vinculada a su sesión anónima; el historial no se duplica. |
| P1 Borradores y sincronización con conexión irregular | ✓ Cada cambio se guarda en el acto; Firestore guarda en caché sin señal y muestra el estado (Sincronizado, Cambios por enviar, Sin conexión). |
| P2 Voz, pagos integrados, importación bancaria | — Fuera de alcance, como pide la especificación |

## Estructura

```
app/src/main/java/cl/bemu/
  data/      Models.kt (entidades de la sección 7), Repository.kt (JSON local y auditoría),
             CloudSync.kt (Firebase: sesión anónima, sincronización de grupos, enlaces web)
  domain/    Money (formato CLP, reparto por mayor residuo), SplitCalculator, GroupCalculator,
             ReceiptParser (OCR → líneas), ShareFormatter, SampleReceipt
  ocr/       OcrEngine (ML Kit; agrupa el texto en filas según su altura)
  ui/split   Inicio, Captura, Revisión, Personas y reparto, Resultado
  ui/group   Grupos, Grupo (resumen, gastos, reglas, miembros, actividad), Gasto rápido, Cierre mensual
app/src/test/  SplitCalculatorTest: los casos de la sección 10 de la especificación
firebase/      Reglas de Firestore, página web de los enlaces (public/index.html) y script de emuladores
```

## Próximos pasos sugeridos

- Probar el parser con boletas chilenas reales (supermercado, restaurante, pagos con tarjeta) y ajustar las heurísticas.
- Que los invitados marquen sus propios productos desde el enlace web (hoy la página es de solo lectura).
- Llevar al servidor la protección de meses cerrados (reglas de Firestore o Cloud Functions, que requieren el plan de pago).
