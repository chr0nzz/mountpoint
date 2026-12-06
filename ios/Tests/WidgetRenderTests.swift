import SwiftUI
import Testing
import WidgetKit
@testable import Mountpoint

@MainActor
struct WidgetRenderTests {
    private static let out = URL(fileURLWithPath: ProcessInfo.processInfo.environment["WIDGET_SHOTS"] ?? NSTemporaryDirectory()).appendingPathComponent("widgets", isDirectory: true)

    private func art() -> UIImage {
        UIGraphicsImageRenderer(size: CGSize(width: 300, height: 300)).image { ctx in
            let colors = [UIColor.systemIndigo.cgColor, UIColor.systemPink.cgColor] as CFArray
            let g = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colors, locations: nil)!
            ctx.cgContext.drawLinearGradient(g, start: .zero, end: CGPoint(x: 300, y: 300), options: [])
        }
    }

    private func render<V: View>(_ name: String, _ size: CGSize, background: some View = Color(white: 0.11), dark: Bool = true, @ViewBuilder _ view: () -> V) throws -> Bool {
        let content = view()
            .padding(16)
            .frame(width: size.width, height: size.height)
            .background(background)
            .clipShape(.rect(cornerRadius: 22))
            .environment(\.colorScheme, dark ? .dark : .light)
            .foregroundStyle(dark ? .white : .black)
        let renderer = ImageRenderer(content: content)
        renderer.scale = 2
        guard let image = renderer.uiImage, let png = image.pngData() else { return false }
        try FileManager.default.createDirectory(at: Self.out, withIntermediateDirectories: true)
        try png.write(to: Self.out.appendingPathComponent(name + ".png"))
        return true
    }

    @Test func rendersEveryDesign() throws {
        var snap = NowPlayingSnapshot.sample
        snap.playing = false
        let e = NowPlayingEntry(date: .now, snap: snap, art: art())
        let small = CGSize(width: 170, height: 170)
        let medium = CGSize(width: 364, height: 170)
        let large = CGSize(width: 364, height: 382)
        #expect(try render("cover-medium", medium) { CoverView(entry: e) })
        #expect(try render("turntable", small) { TurntableView(entry: e) })
        #expect(try render("sleeve", medium) { SleeveView(entry: e) })
        #expect(try render("cassette", medium, background: Color(white: 0.15)) { CassetteView(entry: e) })
        #expect(try render("wheel", small, background: Color(white: 0.14)) { WheelView(entry: e) })
        #expect(try render("bigtype", small) { BigTypeView(entry: e) })
        #expect(try render("lyrics", medium, background: LyricsView.background) { LyricsView(entry: NowPlayingEntry(date: snap.updatedAt.addingTimeInterval(-3), snap: snap, art: art())) })
        #expect(try render("playon", medium) { PlayOnView(entry: e) })
        #expect(try render("large", large) { LargeView(entry: e).padding(-16) })
        #expect(try render("lock-rect", CGSize(width: 170, height: 76)) { LockRectangularView(entry: e) })
        #expect(try render("cover-medium-light", medium, background: Color.white, dark: false) { CoverView(entry: e) })
    }
}
