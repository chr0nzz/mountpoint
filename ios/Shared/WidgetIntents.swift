import AppIntents
import Foundation

enum WidgetCommand: Sendable {
    case toggle, next, previous, shuffle, cycleRepeat
    case output(String)
    case jump(String)
    case favorite
}

@MainActor
enum WidgetBridge {
    static var handler: ((WidgetCommand) async -> Void)?

    static func run(_ command: WidgetCommand) async {
        await handler?(command)
    }
}

struct TogglePlaybackIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Play or Pause"
    static let isDiscoverable = false

    func perform() async throws -> some IntentResult {
        await WidgetBridge.run(.toggle)
        return .result()
    }
}

struct NextTrackIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Next Song"
    static let isDiscoverable = false

    func perform() async throws -> some IntentResult {
        await WidgetBridge.run(.next)
        return .result()
    }
}

struct PreviousTrackIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Previous Song"
    static let isDiscoverable = false

    func perform() async throws -> some IntentResult {
        await WidgetBridge.run(.previous)
        return .result()
    }
}

struct ShuffleIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Shuffle"
    static let isDiscoverable = false

    func perform() async throws -> some IntentResult {
        await WidgetBridge.run(.shuffle)
        return .result()
    }
}

struct RepeatIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Repeat"
    static let isDiscoverable = false

    func perform() async throws -> some IntentResult {
        await WidgetBridge.run(.cycleRepeat)
        return .result()
    }
}

struct ToggleFavoriteIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Favorite Song"
    static let isDiscoverable = false

    func perform() async throws -> some IntentResult {
        await WidgetBridge.run(.favorite)
        return .result()
    }
}

struct PlayQueueItemIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Play Song"
    static let isDiscoverable = false

    @Parameter(title: "Song")
    var item: String

    init() { item = "" }
    init(_ item: String) { self.item = item }

    func perform() async throws -> some IntentResult {
        await WidgetBridge.run(.jump(item))
        return .result()
    }
}

struct SelectOutputIntent: AudioPlaybackIntent {
    static let title: LocalizedStringResource = "Play On"
    static let isDiscoverable = false

    @Parameter(title: "Output")
    var output: String

    init() { output = "" }
    init(_ output: String) { self.output = output }

    func perform() async throws -> some IntentResult {
        await WidgetBridge.run(.output(output))
        return .result()
    }
}
