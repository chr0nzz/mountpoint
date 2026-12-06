import Foundation
import Testing
@testable import Mountpoint

final class SoapStub: URLProtocol, @unchecked Sendable {
    nonisolated(unsafe) static var calls: [(action: String, body: String)] = []
    static let lock = NSLock()

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        let action = (request.value(forHTTPHeaderField: "SOAPACTION") ?? "").trimmingCharacters(in: CharacterSet(charactersIn: "\"")).components(separatedBy: "#").last ?? ""
        var body = Data()
        if let stream = request.httpBodyStream {
            stream.open()
            var buf = [UInt8](repeating: 0, count: 4096)
            while stream.hasBytesAvailable {
                let n = stream.read(&buf, maxLength: buf.count)
                if n <= 0 { break }
                body.append(buf, count: n)
            }
            stream.close()
        } else if let b = request.httpBody {
            body = b
        }
        Self.lock.withLock { Self.calls.append((action, String(decoding: body, as: UTF8.self))) }
        let (status, xml): (Int, String) = switch action {
        case "GetTransportInfo": (200, "<CurrentTransportState>PLAYING</CurrentTransportState>")
        case "GetPositionInfo": (200, "<RelTime>0:00:42</RelTime><TrackDuration>0:03:10</TrackDuration>")
        case "GetVolume": (200, "<CurrentVolume>37</CurrentVolume>")
        case "Seek": (500, "<UPnPError><errorCode>710</errorCode><errorDescription>Seek mode not supported</errorDescription></UPnPError>")
        default: (200, "")
        }
        let payload = Data("<s:Envelope><s:Body><u:\(action)Response>\(xml)</u:\(action)Response></s:Body></s:Envelope>".utf8)
        client?.urlProtocol(self, didReceive: HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: "HTTP/1.1", headerFields: nil)!, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: payload)
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}

@Suite(.serialized)
struct PlayOnTests {
    @Test func parsesSSDPAndDescriptions() throws {
        #expect(SSDP.location("HTTP/1.1 200 OK\r\nLOCATION: http://192.168.1.20:1400/xml/device_description.xml\r\n\r\n") == "http://192.168.1.20:1400/xml/device_description.xml")
        #expect(SSDP.location("HTTP/1.1 200 OK\r\nLocation: https://x/\r\n\r\n") == nil)
        #expect(SSDP.searchMessage().contains("ST: urn:schemas-upnp-org:device:MediaRenderer:1"))

        let sonos = """
        <root><device><friendlyName>192.168.1.20 - Sonos One</friendlyName><manufacturer>Sonos, Inc.</manufacturer><modelName>Sonos One</modelName>
        <roomName>Kitchen &amp; Dining</roomName><UDN>uuid:RINCON_1</UDN>
        <deviceList><device><serviceList>
        <service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType><controlURL>/MediaRenderer/RenderingControl/Control</controlURL></service>
        <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>/MediaRenderer/AVTransport/Control</controlURL></service>
        </serviceList></device></deviceList></device></root>
        """
        let r = try #require(Renderer.parse(sonos, location: "http://192.168.1.20:1400/xml/device_description.xml"))
        #expect(r.name == "Kitchen & Dining")
        #expect(r.id == "uuid:RINCON_1")
        #expect(r.avTransport.absoluteString == "http://192.168.1.20:1400/MediaRenderer/AVTransport/Control")
        #expect(r.rendering?.absoluteString == "http://192.168.1.20:1400/MediaRenderer/RenderingControl/Control")
        #expect(r.kind == "Sonos")

        let tv = "<root><URLBase>http://10.0.0.5:9197/</URLBase><device><friendlyName>Office TV</friendlyName><modelName>Acme TV</modelName><UDN>uuid:tv</UDN><serviceList><service><serviceType>urn:schemas-upnp-org:service:AVTransport:2</serviceType><controlURL>upnp/control/AVTransport1</controlURL></service></serviceList></device></root>"
        let t = try #require(Renderer.parse(tv, location: "http://10.0.0.5:9197/dmr"))
        #expect(t.avTransport.absoluteString == "http://10.0.0.5:9197/upnp/control/AVTransport1")
        #expect(t.rendering == nil)
        #expect(t.tv)
        #expect(Renderer.parse("<root><device><friendlyName>Printer</friendlyName></device></root>", location: "http://x/") == nil)
    }

    @Test func escapesAndClocks() {
        #expect(XMLText.escape("a & <b>") == "a &amp; &lt;b&gt;")
        #expect(XMLText.unescape("a &amp; &lt;b&gt; &#233; &#x41;") == "a & <b> é A")
        #expect(UpnpControl.clock(3725) == "1:02:05")
        #expect(UpnpControl.parseClock("1:02:05.500") == 3725.5)
        #expect(UpnpControl.parseClock("NOT_IMPLEMENTED") == 0)
    }

    @Test func buildsDidlAndVtt() {
        let d = DIDL.item(url: URL(string: "http://1.2.3.4:5/t/i/a%20b.flac")!, mime: "audio/flac", title: "Song <1> & co", artist: "Artist", album: "Album", art: nil, video: false)
        #expect(d.contains("<dc:title>Song &lt;1&gt; &amp; co</dc:title>"))
        #expect(d.contains("object.item.audioItem.musicTrack"))
        #expect(d.contains("protocolInfo=\"http-get:*:audio/flac:DLNA.ORG_OP=01"))
        #expect(MediaServer.srtToVtt("\u{FEFF}1\r\n00:00:00,500 --> 00:00:02,000\r\nHello\r\n") == "WEBVTT\n\n1\n00:00:00.500 --> 00:00:02.000\nHello\n")
        #expect(MediaServer.srtToVtt("WEBVTT\n\nx").hasPrefix("WEBVTT\n\nx"))
    }

    @Test func controlsARenderer() async throws {
        SoapStub.lock.withLock { SoapStub.calls = [] }
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [SoapStub.self]
        let r = Renderer(id: "x", name: "TV", manufacturer: "Acme", model: "M", location: "http://h/d.xml", avTransport: URL(string: "http://h/av")!, rendering: URL(string: "http://h/rc")!)
        let c = UpnpControl(renderer: r, session: URLSession(configuration: config))
        try await c.load(URL(string: "http://x/a&b.mp3")!, metadata: "<DIDL-Lite/>")
        try await c.play()
        #expect(try await c.state() == "PLAYING")
        let p = try await c.position()
        #expect(p.position == 42)
        #expect(p.duration == 190)
        #expect(try await c.volume() == 37)
        try await c.setVolume(150)
        await #expect(throws: UpnpError.self) { try await c.seek(5) }
        let calls = SoapStub.lock.withLock { SoapStub.calls }
        let load = try #require(calls.first { $0.action == "SetAVTransportURI" }?.body)
        #expect(load.contains("<CurrentURI>http://x/a&amp;b.mp3</CurrentURI>"))
        #expect(load.contains("<CurrentURIMetaData>&lt;DIDL-Lite/&gt;</CurrentURIMetaData>"))
        #expect(calls.first { $0.action == "SetVolume" }?.body.contains("<DesiredVolume>100</DesiredVolume>") == true)
        #expect(calls.first { $0.action == "Seek" }?.body.contains("<Target>0:00:05</Target>") == true)
    }

    @Test(.enabled(if: SMBTests.enabled)) func servesOnTheLanWithSubtitles() async throws {
        guard MediaServer.wifiAddress() != nil else { return }
        let target = SMBTests.target
        let secrets = MemorySecrets()
        try secrets.set("mountpoint-test", for: "lan")
        let smb = SMBService(secrets: secrets, connectTimeout: 4)
        let server = Server(id: "lan", name: "lan", host: String(target.split(separator: ":")[0]), port: Int(target.split(separator: ":").last ?? "445") ?? 445, username: "tester")
        let media = MediaServer(smb: smb)
        defer { media.stop() }
        let url = try #require(try await media.lanURL(for: server, Location(serverId: "lan", share: "Media", path: "Movies/Clip.mp4")))
        #expect(url.host() != "127.0.0.1")
        var request = URLRequest(url: url)
        request.setValue("bytes=0-99", forHTTPHeaderField: "Range")
        let (part, response) = try await URLSession.shared.data(for: request)
        let http = try #require(response as? HTTPURLResponse)
        #expect(http.statusCode == 206)
        #expect(http.value(forHTTPHeaderField: "Access-Control-Allow-Origin") == "*")
        #expect(part.count == 100)
        let vtt = try #require(try await media.lanURL(for: server, Location(serverId: "lan", share: "Media", path: "Movies/Clip.en.srt"), vtt: true))
        #expect(vtt.lastPathComponent == "Clip.en.vtt")
        let (body, vr) = try await URLSession.shared.data(from: vtt)
        #expect((vr as? HTTPURLResponse)?.value(forHTTPHeaderField: "Content-Type")?.hasPrefix("text/vtt") == true)
        #expect(String(decoding: body, as: UTF8.self).hasPrefix("WEBVTT\n\n1\n00:00:00.500 --> 00:00:02.000"))
        #expect(media.location(for: url.absoluteString)?.path == "Movies/Clip.mp4")
        let png = Data([0x89, 0x50, 0x4E, 0x47, 1, 2, 3])
        let cover = try #require(try await media.lanURL(image: png))
        #expect(cover.lastPathComponent == "cover")
        let (art, ar) = try await URLSession.shared.data(from: cover)
        #expect((ar as? HTTPURLResponse)?.value(forHTTPHeaderField: "Content-Type") == "image/png")
        #expect(art == png)
    }

    @Test func detectsImageTypes() {
        #expect(MediaServer.imageType(Data([0x89, 0x50, 0x4E, 0x47, 0])) == "image/png")
        #expect(MediaServer.imageType(Data("RIFF0000WEBPVP8 ".utf8)) == "image/webp")
        #expect(MediaServer.imageType(Data([0xFF, 0xD8, 0xFF, 0])) == "image/jpeg")
    }
}
