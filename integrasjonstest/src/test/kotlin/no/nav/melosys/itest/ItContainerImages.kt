package no.nav.melosys.itest

import java.util.Properties

object ItContainerImages {
    private val images = Properties().apply {
        val fil = "/it-containere.properties"
        val strøm = checkNotNull(ItContainerImages::class.java.getResourceAsStream(fil)) { "Fant ikke $fil på classpath" }
        strøm.use { load(it) }
    }

    val oracle: String = image("oracle.image")
    val mock: String = image("mock.image")

    private fun image(nøkkel: String): String =
        checkNotNull(images.getProperty(nøkkel)?.takeIf { it.isNotBlank() }) { "Mangler $nøkkel i it-containere.properties" }
}
