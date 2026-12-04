# Boleta Justa

App Android para dividir boletas y llevar los gastos compartidos de un grupo. Está construida a partir de *Especificación funcional: app para dividir boletas y llevar gastos compartidos* (4 de diciembre de 2026).

**Stack:** Kotlin, Jetpack Compose (Material 3), ML Kit Text Recognition (el OCR corre en el dispositivo), kotlinx.serialization para guardar los datos en un JSON local y Navigation Compose. AGP 9.5.3 · Gradle 9.9.3 · compileSdk 37.2 · minSdk 26.

## Abrir y ejecutar

1. En Android Studio: **File → Open** y elige la carpeta `BoletaJusta`.
2. Espera a que termine la sincronización de Gradle y ejecuta la configuración `app`.
3. Para probarla sin cámara: **Dividir una cuenta → Probar con una boleta de ejemplo**. El ejemplo trae a propósito un Pisco sour leído como $85.000 en vez de $8.500 para mostrar cómo se detecta el descuadre.

Para compilar y correr las pruebas desde la terminal:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

## Qué cubre de la especificación

| Requisito | Estado |
|---|---|
| P0 Captura con cámara, galería o “Compartir” desde otra app | ✓ |
| P0 OCR editable: líneas, cantidad, precio, descuentos, total y lecturas dudosas marcadas | ✓ (ML Kit + parser para boletas chilenas) |
| P0 Conciliación: si el total no cuadra, no se puede seguir y se marcan las líneas sospechosas | ✓ |
| P0 Modo invitado con nombres temporales, sin registro | ✓ |
| P0 Asignación por línea (todos, personas, unidades o partes); quién pagó se registra aparte, con pago mixto | ✓ |
| P0 Cálculo auditable: descuentos, propina y servicio según consumo; mayor residuo en pesos enteros | ✓ |
| P0 Enlace web del resultado | ◐ Comparte un resumen en texto y una **página HTML autocontenida** que se abre en el navegador. Para tener un enlace público revocable hace falta un backend. |
| P1 Grupo persistente, historial y cierre mensual con pagos total, parcial o pendiente | ✓ |
| P1 Reglas por categoría con vigencia y aplicación en bloque con vista previa; meses cerrados y gastos liquidados protegidos | ✓ |
| P1 Invitado que reclama su identidad | ◐ Se hace en el teléfono (el invitado pasa a miembro activo y queda en el registro). Sin cuentas en un servidor. |
| P1 Borradores que no se pierden | ✓ Cada cambio se guarda en el acto. La sincronización entre teléfonos necesita un backend. |
| P2 Voz, pagos integrados, importación bancaria | — Fuera de alcance, como pide la especificación |

## Estructura

```
app/src/main/java/cl/boletajusta/
  data/      Models.kt (entidades de la sección 7), Repository.kt (JSON local y auditoría)
  domain/    Money (formato CLP, reparto por mayor residuo), SplitCalculator, GroupCalculator,
             ReceiptParser (OCR → líneas), ShareFormatter, SampleReceipt
  ocr/       OcrEngine (ML Kit; agrupa el texto en filas según su altura)
  ui/split   Inicio, Captura, Revisión, Personas y reparto, Resultado
  ui/group   Grupos, Grupo (resumen, gastos, reglas, miembros, actividad), Gasto rápido, Cierre mensual
app/src/test/  SplitCalculatorTest: los casos de la sección 10 de la especificación
```

## Próximos pasos sugeridos

- Backend (por ejemplo Firebase o Supabase) para enlaces web revocables, sincronización del grupo y cuentas de usuario.
- Probar el parser con boletas chilenas reales (supermercado, restaurante, pagos con tarjeta) y ajustar las heurísticas.
