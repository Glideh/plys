package fr.plys.mobile.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DlnaTest {
    @Test
    fun searchAsksForMediaRenderers() {
        val search = ssdpSearch()
        assertTrue(search.startsWith("M-SEARCH * HTTP/1.1\r\n"))
        assertTrue("ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n" in search)
        assertTrue(search.endsWith("\r\n\r\n"))
    }

    @Test
    fun answerGivesTheDescriptionUrl() {
        val answer = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nLocation: http://192.168.1.20:9197/dmr\r\n" +
            "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n"
        assertEquals("http://192.168.1.20:9197/dmr", ssdpLocation(answer))
    }

    @Test
    fun searchesAndOddLocationsAreIgnored() {
        assertNull(ssdpLocation("M-SEARCH * HTTP/1.1\r\nLOCATION: http://192.168.1.20/\r\n\r\n"))
        assertNull(ssdpLocation("HTTP/1.1 200 OK\r\nLOCATION: file:///etc/passwd\r\n\r\n"))
        assertNull(ssdpLocation("HTTP/1.1 200 OK\r\nST: upnp:rootdevice\r\n\r\n"))
    }

    @Test
    fun rendererOfAnEmbeddedDevice() {
        val xml = """<?xml version="1.0"?>
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <deviceType>urn:schemas-upnp-org:device:Basic:1</deviceType>
                <friendlyName>Living room</friendlyName>
                <UDN>uuid:root</UDN>
                <deviceList>
                  <device>
                    <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
                    <friendlyName>[TV] Samsung &amp; Co</friendlyName>
                    <UDN>uuid:renderer</UDN>
                    <serviceList>
                      <service>
                        <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                        <controlURL>/rc</controlURL>
                      </service>
                      <service>
                        <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                        <controlURL>upnp/control/AVTransport1</controlURL>
                      </service>
                    </serviceList>
                  </device>
                </deviceList>
              </device>
            </root>"""
        val renderer = parseRenderer(xml, "http://192.168.1.20:9197/dmr/desc.xml")
        assertEquals(Renderer("uuid:renderer", "[TV] Samsung & Co", "http://192.168.1.20:9197/dmr/upnp/control/AVTransport1",
            "urn:schemas-upnp-org:service:AVTransport:1"), renderer)
    }

    @Test
    fun urlBaseResolvesTheControlUrl() {
        val xml = """<root xmlns="urn:schemas-upnp-org:device-1-0"><URLBase>http://10.0.0.5:8080/</URLBase>
            <device><deviceType>urn:schemas-upnp-org:device:MediaRenderer:2</deviceType><friendlyName>NovaCast</friendlyName>
            <UDN>uuid:nova</UDN><serviceList><service><serviceType>urn:schemas-upnp-org:service:AVTransport:2</serviceType>
            <controlURL>/AVTransport/control</controlURL></service></serviceList></device></root>"""
        val renderer = parseRenderer(xml, "http://10.0.0.5:49152/description.xml")
        assertEquals("http://10.0.0.5:8080/AVTransport/control", renderer?.avTransportUrl)
        assertEquals("urn:schemas-upnp-org:service:AVTransport:2", renderer?.avTransportType)
    }

    @Test
    fun theServiceTellingTheFormatsIsFound() {
        val xml = """<root xmlns="urn:schemas-upnp-org:device-1-0"><device>
            <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType><friendlyName>Ampli</friendlyName><UDN>uuid:amp</UDN>
            <serviceList><service><serviceType>urn:schemas-upnp-org:service:ConnectionManager:1</serviceType>
            <controlURL>/ConnectionManager/ctrl</controlURL></service><service>
            <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
            <controlURL>/AVTransport/ctrl</controlURL></service></serviceList></device></root>"""
        val renderer = parseRenderer(xml, "http://10.0.0.3:8080/description.xml")
        assertEquals("http://10.0.0.3:8080/AVTransport/ctrl", renderer?.avTransportUrl)
        assertEquals(UpnpService("urn:schemas-upnp-org:service:ConnectionManager:1", "http://10.0.0.3:8080/ConnectionManager/ctrl"),
            renderer?.connectionManager)
    }

    @Test
    fun onlyRenderersAnnouncingFormatsWithoutVideoAreAudioOnly() {
        assertTrue(audioOnly("http-get:*:audio/mpeg:DLNA.ORG_PN=MP3,http-get:*:audio/mp4:DLNA.ORG_PN=AAC_ISO"))
        assertTrue(audioOnly("http-get:*:audio/x-mpegurl:*,http-get:*:image/jpeg:*"))
        assertFalse(audioOnly("http-get:*:audio/mpeg:DLNA.ORG_PN=MP3, http-get:*:Video/mp4:*"))
        assertFalse(audioOnly("http-get:*:audio/mpeg:*,http-get:*:application/vnd.apple.mpegurl:*"))
        assertFalse(audioOnly("http-get:*:*:*"))
        // Telling nothing is no reason to hide a renderer.
        assertFalse(audioOnly(""))
        assertFalse(audioOnly(null))
    }

    @Test
    fun devicesThatCannotBeToldWhatToPlayAreLeftOut() {
        val server = """<root xmlns="urn:schemas-upnp-org:device-1-0"><device>
            <deviceType>urn:schemas-upnp-org:device:MediaServer:1</deviceType><friendlyName>NAS</friendlyName>
            <serviceList><service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
            <controlURL>/av</controlURL></service></serviceList></device></root>"""
        assertNull(parseRenderer(server, "http://10.0.0.2/"))
        assertNull(parseRenderer("not xml", "http://10.0.0.2/"))
        assertNull(parseRenderer("""<!DOCTYPE root [<!ENTITY x SYSTEM "file:///etc/hosts">]><root>&x;</root>""", "http://10.0.0.2/"))
    }

    @Test
    fun envelopeEscapesItsArguments() {
        val envelope = soapEnvelope("urn:schemas-upnp-org:service:AVTransport:1", "SetAVTransportURI",
            listOf("InstanceID" to "0", "CurrentURI" to "http://h/a?b=1&c=2"))
        assertTrue("<u:SetAVTransportURI xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">" in envelope)
        assertTrue("<CurrentURI>http://h/a?b=1&amp;c=2</CurrentURI>" in envelope)
    }

    @Test
    fun metadataNamesTheTitleAndTheStream() {
        assertTrue("http-get:*:video/mpeg:*" in didlLite("Film", "http://h/s/stream.ts"))
        val didl = didlLite("Tom & Jerry <1>", "http://h/s/master.m3u8")
        assertTrue("<dc:title>Tom &amp; Jerry &lt;1&gt;</dc:title>" in didl)
        assertTrue("protocolInfo=\"http-get:*:application/vnd.apple.mpegurl:*\">http://h/s/master.m3u8</res>" in didl)
    }

    @Test
    fun resultListsTheOutputArguments() {
        val answer = """<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>
            <u:GetPositionInfoResponse xmlns:u="urn:schemas-upnp-org:service:AVTransport:1">
            <Track>1</Track><TrackDuration>01:30:00</TrackDuration><RelTime>0:12:34.500</RelTime>
            </u:GetPositionInfoResponse></s:Body></s:Envelope>"""
        val result = soapResult(answer)
        assertEquals("0:12:34.500", result["RelTime"])
        assertEquals("01:30:00", result["TrackDuration"])
    }

    @Test
    fun faultThrowsItsDescription() {
        val answer = """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><s:Fault>
            <faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail>
            <UPnPError xmlns="urn:schemas-upnp-org:control-1-0"><errorCode>714</errorCode>
            <errorDescription>Illegal MIME-type</errorDescription></UPnPError></detail></s:Fault></s:Body></s:Envelope>"""
        try {
            soapResult(answer)
            fail()
        } catch (error: DlnaException) {
            assertEquals("Illegal MIME-type", error.message)
        }
    }

    @Test
    fun upnpTimesInSeconds() {
        assertEquals(754.5, upnpSeconds("0:12:34.500")!!, 0.001)
        assertEquals(5400.0, upnpSeconds("01:30:00")!!, 0.001)
        assertEquals(5.0, upnpSeconds("0:00:05.1/30")!!, 0.001)
        assertNull(upnpSeconds("NOT_IMPLEMENTED"))
        assertNull(upnpSeconds(null))
    }

    @Test
    fun `Google Cast devices listed first, then by name, with the one picked kept`() {
        val tv = Renderer("uuid:tv", "Atelier", "http://tv/control", "urn:schemas-upnp-org:service:AVTransport:1")
        val cast = GoogleCastDevice("cast-route", "salon")
        val gone = GoogleCastDevice("gone-route", "Bureau")
        assertEquals(listOf(gone, cast, tv), receiverList(listOf(tv, cast), gone))
        assertEquals(listOf(cast, tv), receiverList(listOf(tv, cast), cast))
    }
}
