package cl.bemu

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import cl.bemu.data.Repository
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Pruebas de UI de los flujos principales. Corren en un emulador o teléfono:
 *   .\gradlew.bat connectedDebugAndroidTest
 * Ojo: borran los datos de la app instalada en ese dispositivo.
 */
@RunWith(AndroidJUnit4::class)
class FlowsTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Before
    fun cleanState() {
        Repository.get(rule.activity).resetForTests()
        rule.waitForIdle()
    }

    private fun click(text: String) = rule.onNodeWithText(text).performClick()

    private fun field(label: String) = rule.onNode(hasSetTextAction() and hasText(label))

    private fun scrollTo(matcher: SemanticsMatcher) =
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(matcher)

    /** Caso 10.1 y 10.3 de la especificación: boleta con un precio mal leído, corrección y reparto. */
    @Test
    fun boletaDeEjemplo_seBloqueaHastaCorregir_yReparteExacto() {
        click("Dividir una cuenta")
        click("Probar con una boleta de ejemplo")

        // El Pisco sour leído como $85.000 descuadra la boleta y bloquea el avance.
        rule.onNodeWithText("Sobran $76.500", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Continuar: personas y reparto").assertIsNotEnabled()

        // Corregir borrando y escribiendo, como haría una persona (regresión del bug "85000").
        scrollTo(hasText("Corregir"))
        click("Corregir")
        field("Precio unitario").performTextClearance()
        field("Precio unitario").performTextInput("8500")

        rule.onNodeWithText("La boleta cuadra con el total impreso.").assertIsDisplayed()
        rule.onNodeWithText("Continuar: personas y reparto").assertIsEnabled().performClick()

        listOf("Ana", "Beto", "Caro", "Dani").forEach { name ->
            field("Nombre").performTextInput(name)
            click("Agregar")
        }
        field("Nombre").performImeAction() // campo vacío: "listo" cierra el teclado
        // Chips: [0] lista de personas, [1] pagador.
        rule.onAllNodesWithText("Ana")[1].performClick()
        click("Resto: todos")
        click("Ver resultado")

        rule.onNodeWithText("$87.010").assertIsDisplayed()
        rule.onNodeWithText("pagaste $87.010", substring = true).assertIsDisplayed()
        // Los otros tres le transfieren a Ana.
        rule.onAllNodesWithText("→ Ana", substring = true).assertCountEquals(3)
    }

    /** Caso 10.4: gasto del hogar, saldo, pago anotado, cierre de mes y protección del mes cerrado. */
    @Test
    fun grupo_gastoRapido_pago_yCierreMensual() {
        click("Mis grupos")
        click("+ Crear grupo")
        field("Nombre (ej.: Depto Ñuñoa)").performTextInput("Casa")
        field("Miembros, separados por coma").performTextInput("Ana, Beto")
        click("Crear")

        click("+ Gasto rápido")
        field("Concepto (ej.: Arriendo diciembre)").performTextInput("Arriendo diciembre")
        click("Arriendo")
        field("Monto").performTextInput("600000")
        rule.onAllNodesWithText("Ana")[0].performClick() // pagadora
        rule.onNodeWithText("Guardar gasto").performScrollTo().performClick()

        rule.onNodeWithText("le deben $300.000").assertIsDisplayed()
        rule.onNodeWithText("debe $300.000").assertIsDisplayed()

        click("Cierre mensual y pagos")
        click("Anotar pago")
        click("Guardar") // Pagado por defecto
        rule.onAllNodesWithText("al día").assertCountEquals(2)

        rule.onNodeWithText("Confirmar cierre", substring = true).performScrollTo().performClick()
        click("Cerrar mes")
        rule.onNodeWithText("Reabrir mes").assertIsDisplayed()

        rule.onNodeWithContentDescription("Atrás").performClick()
        click("Gastos")
        click("Arriendo diciembre")
        rule.onNodeWithText("está cerrado", substring = true).assertIsDisplayed()
    }

    /** Varios nombres de una vez ("Ana, Beto") y reparto en modo "Por persona". */
    @Test
    fun porPersona_conNombresSeparadosPorComa() {
        click("Dividir una cuenta")
        click("Ingresar a mano")
        click("+ Agregar línea")
        field("Descripción").performTextInput("Completo")
        field("Precio unitario").performTextInput("3500")
        scrollTo(hasText("La boleta no trae total impreso; revisé las líneas."))
        click("La boleta no trae total impreso; revisé las líneas.")
        click("Continuar: personas y reparto")

        field("Nombre").performTextInput("Ana, Beto")
        click("Agregar")
        field("Nombre").performImeAction() // campo vacío: "listo" cierra el teclado
        rule.onAllNodesWithText("Ana")[1].performClick() // pagadora
        scrollTo(hasText("Por persona"))
        click("Por persona")
        // Ana está elegida por defecto: marca su producto.
        scrollTo(hasText("¿Qué consumió Ana?"))
        rule.onNodeWithText("¿Qué consumió Ana?").assertIsDisplayed()
        rule.onAllNodesWithText("Completo").onFirst().performClick()

        rule.onNodeWithText("Ver resultado").assertIsEnabled().performClick()
        rule.onNodeWithText("Nadie debe transferir: cada uno pagó lo suyo.").assertIsDisplayed()
        // El teclado se cierra al cambiar de pantalla: la tarjeta de Ana queda a la vista.
        rule.onNodeWithText("pagaste $3.500; quedas al día", substring = true).assertIsDisplayed()
        rule.onAllNodesWithText("→", substring = true).assertCountEquals(0)
    }

    /** Un total descuadrado nunca llega al resultado: sin total impreso hay que confirmarlo a mano. */
    @Test
    fun ingresoManual_sinTotalImpreso_pideConfirmacion() {
        click("Dividir una cuenta")
        click("Ingresar a mano")
        click("+ Agregar línea")
        field("Descripción").performTextInput("Completo")
        field("Precio unitario").performTextInput("3500")

        rule.onNodeWithText("Ingresa el total impreso para verificar la boleta.").assertIsDisplayed()
        rule.onNodeWithText("Continuar: personas y reparto").assertIsNotEnabled()

        scrollTo(hasText("La boleta no trae total impreso; revisé las líneas."))
        click("La boleta no trae total impreso; revisé las líneas.")
        rule.onNodeWithText("Continuar: personas y reparto").assertIsEnabled()
    }
}
