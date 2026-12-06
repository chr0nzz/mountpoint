import Testing
@testable import Mountpoint

struct FolderTypeTests {
    @Test func matchesCommonNames() {
        #expect(FolderType.of("Music") == .music)
        #expect(FolderType.of("music_library") == .music)
        #expect(FolderType.of("Movies 4K") == .movies)
        #expect(FolderType.of("Kids Movies") == .movies)
        #expect(FolderType.of("TV Shows") == .tv)
        #expect(FolderType.of("tv-shows") == .tv)
        #expect(FolderType.of("Anime") == .tv)
        #expect(FolderType.of("DCIM") == .photos)
        #expect(FolderType.of("Downloads") == .downloads)
        #expect(FolderType.of("Docs") == .documents)
        #expect(FolderType.of("eBooks") == .books)
        #expect(FolderType.of("Time Machine") == .backups)
        #expect(FolderType.of("ROMs") == .games)
    }

    @Test func leavesOtherFoldersPlain() {
        #expect(FolderType.of("Banff") == nil)
        #expect(FolderType.of("Projects 2026") == nil)
        #expect(FolderType.of("") == nil)
        #expect(FolderType.of(nil) == nil)
        #expect(FolderType.of("Musical theatre notes") == nil)
    }

    @Test func tintsFollowContent() {
        #expect(FolderType.music.kind == .audio)
        #expect(FolderType.tv.kind == .video)
        #expect(FolderType.downloads.kind == nil)
    }
}
