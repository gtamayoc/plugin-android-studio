package io.github.gtamayoc.devtoolbox

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Comprueba que todas las clases citadas en plugin.xml existen. Un nombre mal escrito ahí no lo detecta
 * `buildPlugin`, y el IDE solo lo mostraría al cargar el plugin.
 */
class PluginXmlTest {

    private val classAttributes = setOf("implementation", "serviceImplementation", "factoryClass", "instance", "class")

    @Test
    fun everyClassNamedInPluginXmlExists() {
        val stream = javaClass.getResourceAsStream("/META-INF/plugin.xml")
        assertNotNull("Falta META-INF/plugin.xml", stream)

        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(stream)
        val elements = doc.getElementsByTagName("*")

        val missing = mutableListOf<String>()
        var checked = 0
        for (i in 0 until elements.length) {
            val element = elements.item(i) as Element
            for (attribute in classAttributes) {
                if (!element.hasAttribute(attribute)) continue
                val className = element.getAttribute(attribute)
                checked++
                try {
                    Class.forName(className, false, javaClass.classLoader)
                } catch (_: ClassNotFoundException) {
                    missing += "$attribute=\"$className\""
                }
            }
        }

        assertTrue("No se encontró ninguna clase en plugin.xml", checked > 0)
        assertTrue("Clases citadas en plugin.xml que no existen: $missing", missing.isEmpty())
    }

    /** La descripción se define solo en plugin.xml; el build no debe volver a sustituirla por otra más corta. */
    @Test
    fun packagedDescriptionKeepsMainTerms() {
        val stream = javaClass.getResourceAsStream("/META-INF/plugin.xml")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(stream)
        val description = doc.getElementsByTagName("description").item(0).textContent

        for (term in listOf("ADB", "Android Studio", "IntelliJ IDEA", "Wireless debugging", "APK")) {
            assertTrue("Falta «$term» en la descripción", description.contains(term))
        }
    }
}
