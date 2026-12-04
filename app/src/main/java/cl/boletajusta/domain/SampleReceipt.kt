package cl.boletajusta.domain

/** Boleta de ejemplo para probar el flujo sin cámara (etapa 0: prototipo). */
object SampleReceipt {
    val rows = listOf(
        OcrRow("RESTAURANTE LA PICADA"),
        OcrRow("Av. Italia 1234, Providencia"),
        OcrRow("Fecha: 04/12/2026 21:40"),
        OcrRow("Empanadas de pino (entrada)  9.600"),
        OcrRow("2 x 12.900 Lomo a lo pobre  25.800"),
        OcrRow("Pastel de choclo  10.900"),
        OcrRow("Reineta a la plancha  11.500"),
        OcrRow("4 x 3.200 Bebida  12.800"),
        OcrRow("Pisco sour  85.000", confidence = 0.62f),
        OcrRow("SUBTOTAL  79.100"),
        OcrRow("Propina sugerida 10%  7.910"),
        OcrRow("TOTAL  87.010"),
    )
}
