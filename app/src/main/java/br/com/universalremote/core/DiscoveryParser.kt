package br.com.universalremote.core

import java.io.ByteArrayInputStream
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory

data class Advertisement(val host: String, val location: String)

class DialDeviceIdentifier : DeviceIdentifier {
    override fun identify(advertisement: Advertisement, descriptionXml: String): FireDevice? =
        DiscoveryParser.device(advertisement, descriptionXml)
}

object DiscoveryParser {
    const val DIAL = "urn:dial-multiscreen-org:service:dial:1"

    fun isLocalIpv4(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4 || parts.any { it.isEmpty() || it.any { c -> !c.isDigit() } || (it.toIntOrNull() ?: 256) !in 0..255 }) return false
        val p = parts.map { it.toInt() }
        return p[0] == 10 || p[0] == 192 && p[1] == 168 || p[0] == 172 && p[1] in 16..31 || p[0] == 169 && p[1] == 254
    }

    fun advertisement(packet: String, sourceHost: String): Advertisement? = runCatching {
        if (!isLocalIpv4(sourceHost) || (!packet.startsWith("HTTP/1.1 200", ignoreCase = true) && !packet.startsWith("NOTIFY", ignoreCase = true))) return null
        val headers = packet.lineSequence().drop(1).mapNotNull { line ->
            val split = line.indexOf(':')
            if (split < 1) null else line.substring(0, split).trim().lowercase() to line.substring(split + 1).trim()
        }.toMap()
        val loc = headers["location"] ?: return null
        val uri = URI(loc)
        if (uri.scheme != "http" || uri.host != sourceHost || uri.userInfo != null || uri.fragment != null ||
            uri.port != -1 && uri.port !in 1..65535) return null
        Advertisement(sourceHost, uri.toASCIIString())
    }.getOrNull()

    fun device(ad: Advertisement, xml: String): FireDevice? = runCatching {
        if (xml.length > 131072 || xml.contains("<!DOCTYPE", true) || xml.contains("<!ENTITY", true)) return null
        val factory = DocumentBuilderFactory.newInstance().apply { isExpandEntityReferences = false }
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
        fun tag(name: String): String? = doc.getElementsByTagName(name).item(0)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
        val isRoku = xml.contains("<device-info>", ignoreCase = true) || xml.contains("roku", ignoreCase = true)
        val manufacturer = tag("manufacturer").orEmpty().ifBlank { if (isRoku) "Roku" else "" }
        val model = tag("modelName") ?: tag("model-name")
        val name = tag("friendlyName") ?: tag("user-device-name") ?: tag("friendly-device-name")
        val deviceType = tag("deviceType").orEmpty().lowercase()
        if (deviceType.contains("gateway") || deviceType.contains("wan") || deviceType.contains("printer")) return null

        val id = tag("UDN") ?: tag("udn") ?: tag("serialNumber") ?: tag("serial-number") ?: "tv:${ad.host}"
        val isRecognized = manufacturer.isNotBlank() || !name.isNullOrBlank() || !model.isNullOrBlank() || xml.contains("<device", true) || isRoku
        if (!isRecognized) return null

        val macWifiMatch = Regex("""macWifi=["']?([a-fA-F0-9]+)["']?""").find(xml)?.groupValues?.get(1)
        val macEthMatch = Regex("""macEthernet=["']?([a-fA-F0-9]+)["']?""").find(xml)?.groupValues?.get(1)
        val macMatch = Regex("""mac=["']?([a-fA-F0-9]+)["']?""").find(xml)?.groupValues?.get(1)
        val rawMac = macWifiMatch ?: macEthMatch ?: macMatch
        val resolvedMac = rawMac?.chunked(2)?.joinToString(":")
        val rawBrand = Regex("""brand=["']?([a-zA-Z0-9]+)["']?""").find(xml)?.groupValues?.get(1)?.lowercase()

        val isVidaa = xml.contains("vidaa", true) || xml.contains("transport_protocol", true) || rawBrand == "tos" || rawBrand == "his"
        val isToshiba = manufacturer.contains("toshiba", true) || model?.contains("C350", true) == true || name?.contains("toshiba", true) == true || rawBrand == "tos"
        val isHisense = manufacturer.contains("hisense", true) || name?.contains("hisense", true) == true || rawBrand == "his"
        val isSamsung = manufacturer.contains("samsung", true) || name?.contains("samsung", true) == true || xml.contains("SEC_HHP", true)
        val isLg = manufacturer.contains("lg", true) || name?.contains("lg", true) == true || xml.contains("webOS", true) || xml.contains("LG Electronics", true)
        val isTcl = manufacturer.contains("tcl", true) || name?.contains("tcl", true) == true
        val isSony = manufacturer.contains("sony", true) || name?.contains("sony", true) == true || xml.contains("BRAVIA", true)
        val isPhilips = manufacturer.contains("philips", true) || name?.contains("philips", true) == true || xml.contains("TP Vision", true)
        val isPanasonic = manufacturer.contains("panasonic", true) || name?.contains("panasonic", true) == true
        val isFireTv = manufacturer.contains("amazon", true) || model?.startsWith("AFT", true) == true || name?.contains("fire", true) == true || xml.contains("whisperplay", true) || xml.contains("amzn", true)

        val detectedBrand = when {
            isRoku -> "roku"
            isToshiba -> "tos"
            isHisense -> "his"
            isSamsung -> "samsung"
            isLg -> "lg"
            isTcl -> "tcl"
            isSony -> "sony"
            isPhilips -> "philips"
            isPanasonic -> "panasonic"
            isFireTv -> "amazon"
            else -> rawBrand
        }

        val system = when {
            isToshiba || isHisense || isVidaa -> "vidaa"
            isRoku -> "roku"
            isFireTv -> "firetv"
            isSamsung -> "samsung"
            isLg -> "lg"
            isTcl -> "tcl"
            isSony -> "sony"
            isPhilips -> "philips"
            isPanasonic -> "panasonic"
            else -> "smarttv"
        }

        val tvName = when {
            isToshiba && (name == "Living Room TV" || name == null || name == "Renderer") -> "Toshiba Smart TV"
            isHisense && (name == "Living Room TV" || name == null || name == "Renderer") -> "Hisense Smart TV"
            !name.isNullOrBlank() -> name
            isToshiba -> "Toshiba Smart TV"
            isHisense -> "Hisense Smart TV"
            isSamsung -> "Samsung Smart TV"
            isLg -> "LG Smart TV"
            isTcl -> "TCL Smart TV"
            isSony -> "Sony Bravia TV"
            isPhilips -> "Philips Smart TV"
            isPanasonic -> "Panasonic TV"
            isRoku -> "Roku TV"
            isFireTv -> "Fire TV"
            manufacturer.isNotBlank() -> "$manufacturer Smart TV"
            else -> "Smart TV"
        }

        val tvModel = model?.takeIf { it.isNotBlank() }

        FireDevice(id, ad.host, tvName, tvModel, system, resolvedMac, detectedBrand)
    }.getOrNull()
}
