package fr.plys.mobile.cast

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * A UPnP/DLNA media renderer of the local network (a TV's built-in renderer such as a Samsung's, or an app like
 * NovaCast) that plays a URL it is given. [id] is the device's UDN, stable across searches. [connectionManager] tells
 * the formats it plays, null when it has none.
 */
data class Renderer(
    override val id: String, override val name: String, val avTransportUrl: String, val avTransportType: String,
    val connectionManager: UpnpService? = null,
) : Receiver

data class UpnpService(val type: String, val controlUrl: String)

class DlnaException(message: String) : java.io.IOException(message)

const val SSDP_ADDRESS = "239.255.255.250"
const val SSDP_PORT = 1900
const val MEDIA_RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:1"
private const val AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:"
private const val CONNECTION_MANAGER = "urn:schemas-upnp-org:service:ConnectionManager:"

/** The SSDP search a renderer answers with the URL of its description. */
fun ssdpSearch(target: String = MEDIA_RENDERER, maxWaitSeconds: Int = 2): String =
    "M-SEARCH * HTTP/1.1\r\nHOST: $SSDP_ADDRESS:$SSDP_PORT\r\nMAN: \"ssdp:discover\"\r\nMX: $maxWaitSeconds\r\nST: $target\r\n\r\n"

/** The LOCATION of an SSDP answer, the URL of the device's description; null for anything else. */
fun ssdpLocation(response: String): String? {
    val lines = response.split("\r\n", "\n")
    if (!lines.first().trim().uppercase(Locale.ROOT).startsWith("HTTP/1.1 200")) return null
    val location = lines.drop(1).firstNotNullOfOrNull { line ->
        val colon = line.indexOf(':')
        if (colon > 0 && line.substring(0, colon).trim().equals("LOCATION", ignoreCase = true)) line.substring(colon + 1).trim() else null
    } ?: return null
    return location.toHttpUrlOrNull()?.toString()
}

/** The first media renderer of a device description that can be told what to play, with its control URL made absolute. */
fun parseRenderer(xml: String, location: String): Renderer? {
    val document = parseXml(xml) ?: return null
    val base = document.documentElement.child("URLBase")?.textContent?.trim()?.toHttpUrlOrNull()
        ?: location.toHttpUrlOrNull() ?: return null
    val devices = document.getElementsByTagNameNS("*", "device")
    for (index in 0 until devices.length) {
        val device = devices.item(index) as Element
        if (device.child("deviceType")?.textContent?.contains(":MediaRenderer:") != true) continue
        val services = device.child("serviceList")?.children("service").orEmpty().mapNotNull { service ->
            val type = service.child("serviceType")?.textContent?.trim() ?: return@mapNotNull null
            // Only http and https URLs resolve.
            service.child("controlURL")?.textContent?.trim()?.let(base::resolve)?.let { type to it }
        }
        val (type, control) = services.firstOrNull { it.first.startsWith(AV_TRANSPORT) } ?: continue
        val formats = services.firstOrNull { it.first.startsWith(CONNECTION_MANAGER) }?.let { UpnpService(it.first, it.second.toString()) }
        val id = device.child("UDN")?.textContent?.trim().orEmpty().ifEmpty { control.toString() }
        val name = device.child("friendlyName")?.textContent?.trim().orEmpty().ifEmpty { control.host }
        return Renderer(id, name, control.toString(), type, formats)
    }
    return null
}

/**
 * Whether the formats a renderer announces (the Sink of GetProtocolInfo, such as "http-get:*:video/mp4:*,…") leave out
 * any video, as those of an audio amplifier do. An empty list tells nothing, and a renderer announcing videos may play
 * others than those listed: Samsung TVs read HLS without announcing it.
 */
fun audioOnly(sink: String?): Boolean {
    val types = sink.orEmpty().split(',').mapNotNull { it.split(':').getOrNull(2)?.trim()?.lowercase(Locale.ROOT)?.takeIf(String::isNotEmpty) }
    return types.isNotEmpty() && types.none { it.startsWith("video/") || it.startsWith("*") || (it.startsWith("application/") && it.endsWith("mpegurl")) }
}

private fun String.xmlEscaped(): String = buildString {
    for (char in this@xmlEscaped) when (char) {
        '&' -> append("&amp;")
        '<' -> append("&lt;")
        '>' -> append("&gt;")
        '"' -> append("&quot;")
        '\'' -> append("&apos;")
        else -> append(char)
    }
}

/** A SOAP call of the AVTransport service; arguments are escaped, in the order the service defines. */
fun soapEnvelope(serviceType: String, action: String, arguments: List<Pair<String, String>>): String = buildString {
    append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
    append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">")
    append("<s:Body><u:$action xmlns:u=\"${serviceType.xmlEscaped()}\">")
    for ((name, value) in arguments) append("<$name>${value.xmlEscaped()}</$name>")
    append("</u:$action></s:Body></s:Envelope>")
}

const val HLS_MIME = "application/vnd.apple.mpegurl"

const val MPEG_TS_MIME = "video/mpeg"

/** The type of the stream at [url]: the server's continuous MPEG-TS stream, or an HLS playlist. */
fun streamMime(url: String): String = if (url.substringBefore('?').endsWith(".ts")) MPEG_TS_MIME else HLS_MIME

/** The DIDL-Lite metadata renderers show while playing: the title, and the kind of stream to expect. */
fun didlLite(title: String, url: String, mime: String = streamMime(url)): String =
    "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
        "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
        "<item id=\"plys\" parentID=\"0\" restricted=\"1\"><dc:title>${title.xmlEscaped()}</dc:title>" +
        "<upnp:class>object.item.videoItem</upnp:class>" +
        "<res protocolInfo=\"http-get:*:$mime:*\">${url.xmlEscaped()}</res></item></DIDL-Lite>"

/** The output arguments of a SOAP answer by name; a fault throws with its UPnP error description. */
fun soapResult(xml: String): Map<String, String> {
    val document = parseXml(xml) ?: throw DlnaException("unreadable answer")
    val body = document.documentElement.children().firstOrNull { it.localName() == "Body" } ?: throw DlnaException("no SOAP body")
    val result = body.children().firstOrNull() ?: return emptyMap()
    if (result.localName() == "Fault") {
        val description = document.getElementsByTagNameNS("*", "*").let { all ->
            (0 until all.length).map { all.item(it) as Element }.firstOrNull { it.localName() == "errorDescription" }?.textContent
        }
        throw DlnaException(description ?: result.textContent.trim())
    }
    return result.children().associate { it.localName() to it.textContent.trim() }
}

/** A UPnP duration such as 1:02:03 or 0:00:05.500 in seconds; null when the renderer does not know it. */
fun upnpSeconds(value: String?): Double? {
    val parts = value?.trim()?.split(':')?.takeIf { it.size == 3 } ?: return null
    val hours = parts[0].toLongOrNull() ?: return null
    val minutes = parts[1].toLongOrNull() ?: return null
    // Some renderers add a fraction, either decimal or as F0/F1 frames: only the seconds are kept.
    val seconds = parts[2].substringBefore('.').toLongOrNull() ?: return null
    val fraction = parts[2].substringAfter('.', "").takeIf { it.all(Char::isDigit) && it.isNotEmpty() }?.let { "0.$it".toDouble() } ?: 0.0
    return hours * 3600.0 + minutes * 60.0 + seconds + fraction
}

/**
 * Descriptions come from any device of the network: document type declarations, and with them external entities,
 * are refused when the parser supports it; Android's does not load them anyway.
 */
private fun parseXml(xml: String): Document? = try {
    val factory = DocumentBuilderFactory.newInstance()
    factory.isNamespaceAware = true
    factory.isExpandEntityReferences = false
    runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
    factory.newDocumentBuilder().parse(ByteArrayInputStream(xml.trim().toByteArray(Charsets.UTF_8)))
} catch (_: Exception) {
    null
}

private fun Element.localName(): String = localName ?: tagName.substringAfter(':')

private fun Element.children(name: String? = null): List<Element> {
    val nodes = childNodes
    return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }.filter { name == null || it.localName() == name }
}

private fun Element.child(name: String): Element? = children(name).firstOrNull()
