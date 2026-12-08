package no.nav.melosys.service.innsyn

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.ErrorHandler
import org.xml.sax.InputSource
import org.xml.sax.SAXParseException
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/** Hvor i et dokument en ident står: JSON-stien, elementstien i XML, eller tegnposisjonen i annen tekst. */
data class Identplassering(val format: String, val stier: List<String>)

internal object Identsøk {
    private val jsonMapper = JsonMapper.builder().build()

    /**
     * Bare der identen står som et helt tall, ikke som del av et lengre tall (D38): `dbms_lob.instr` treffer også
     * delstrenger. Gir `null` når ingen av identene står slik.
     */
    fun finn(dokument: String, identer: Collection<String>): Identplassering? {
        val mønstre = identer.distinct().map { Regex("""(?<!\d)${Regex.escape(it)}(?!\d)""") }
        fun treffer(verdi: String) = mønstre.any { it.containsMatchIn(verdi) }

        val tekst = dokument.trim()
        val struktur = when {
            tekst.startsWith("{") || tekst.startsWith("[") ->
                lesJson(tekst)?.let { Identplassering("JSON", jsonStier(it, "$", ::treffer).distinct()) }
            tekst.startsWith("<") -> lesXml(tekst)?.let { Identplassering("XML", xmlStier(it, "", ::treffer)) }
            else -> null
        }
        // Stiene dekker ikke alt, for eksempel et elementnavn eller en kommentar i XML, så et treff i teksten beholdes.
        val plassering = struktur?.takeIf { it.stier.isNotEmpty() }
            ?: Identplassering("TEKST", mønstre.flatMap { it.findAll(dokument).map { treff -> "tegn ${treff.range.first}" } }.distinct())

        return plassering.takeIf { it.stier.isNotEmpty() }
    }

    private fun lesJson(tekst: String): JsonNode? =
        try {
            jsonMapper.readTree(tekst)
        } catch (_: JacksonException) {
            null
        }

    private fun jsonStier(node: JsonNode, sti: String, treffer: (String) -> Boolean): List<String> = when {
        node.isObject -> node.properties().flatMap { (navn, verdi) ->
            listOfNotNull("$sti.$navn".takeIf { treffer(navn) }) + jsonStier(verdi, "$sti.$navn", treffer)
        }
        node.isArray -> node.values().flatMapIndexed { i, verdi -> jsonStier(verdi, "$sti[$i]", treffer) }
        node.isValueNode && treffer(node.asString()) -> listOf(sti)
        else -> emptyList()
    }

    private fun lesXml(tekst: String): Element? =
        try {
            DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
                isXIncludeAware = false
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            }.newDocumentBuilder().apply { setErrorHandler(StilleFeilhåndtering) }
                .parse(InputSource(StringReader(tekst))).documentElement
        } catch (_: Exception) {
            null
        }

    private fun xmlStier(element: Element, forelder: String, treffer: (String) -> Boolean): List<String> {
        val sti = "$forelder/${element.localName ?: element.tagName}${søskenindeks(element)}"
        val attributter = (0 until element.attributes.length).map { element.attributes.item(it) }
            .filter { treffer(it.nodeValue) }
            .map { "$sti/@${it.nodeName}" }
        val barn = (0 until element.childNodes.length).map { element.childNodes.item(it) }
        val egenTekst = barn.filter { it.nodeType == Node.TEXT_NODE || it.nodeType == Node.CDATA_SECTION_NODE }
            .joinToString("") { it.nodeValue }
        return listOfNotNull(sti.takeIf { treffer(egenTekst) }) + attributter +
            barn.filterIsInstance<Element>().flatMap { xmlStier(it, sti, treffer) }
    }

    private fun søskenindeks(element: Element): String {
        val forelder = element.parentNode as? Element ?: return ""
        val søsken = (0 until forelder.childNodes.length).map { forelder.childNodes.item(it) }
            .filterIsInstance<Element>().filter { it.tagName == element.tagName }
        return if (søsken.size > 1) "[${søsken.indexOf(element) + 1}]" else ""
    }
}

/** Standardhåndteringen skriver parsefeil til stderr; her er en feil bare et tegn på at dokumentet ikke er XML. */
private object StilleFeilhåndtering : ErrorHandler {
    override fun warning(exception: SAXParseException) = Unit
    override fun error(exception: SAXParseException) = throw exception
    override fun fatalError(exception: SAXParseException) = throw exception
}
