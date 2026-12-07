import Foundation
import GRDB

enum AppDatabase {
    static func migrator() -> DatabaseMigrator {
        var m = DatabaseMigrator()
        m.registerMigration("v1") { db in
            try db.create(table: "servers") { t in
                t.primaryKey("id", .text)
                t.column("name", .text).notNull()
                t.column("host", .text).notNull()
                t.column("altHost", .text).notNull().defaults(to: "")
                t.column("port", .integer).notNull().defaults(to: 445)
                t.column("username", .text).notNull().defaults(to: "")
                t.column("domain", .text).notNull().defaults(to: "")
                t.column("share", .text).notNull().defaults(to: "")
                t.column("encrypt", .boolean).notNull().defaults(to: false)
                t.column("createdAt", .datetime).notNull()
            }
            try db.create(table: "favorites") { t in
                t.autoIncrementedPrimaryKey("id")
                t.column("serverId", .text).notNull().indexed().references("servers", onDelete: .cascade)
                t.column("share", .text).notNull()
                t.column("path", .text).notNull()
                t.column("name", .text).notNull()
                t.uniqueKey(["serverId", "share", "path"])
            }
            try db.create(table: "recents") { t in
                t.autoIncrementedPrimaryKey("id")
                t.column("serverId", .text).notNull().references("servers", onDelete: .cascade)
                t.column("share", .text).notNull()
                t.column("path", .text).notNull()
                t.column("name", .text).notNull()
                t.column("isDirectory", .boolean).notNull()
                t.column("openedAt", .datetime).notNull()
                t.uniqueKey(["serverId", "share", "path"])
            }
        }
        m.registerMigration("v2") { db in
            try db.alter(table: "servers") { t in
                t.add(column: "icon", .text).notNull().defaults(to: "nas")
            }
        }
        m.registerMigration("v3") { db in
            try db.create(table: "offline") { t in
                t.autoIncrementedPrimaryKey("id")
                t.column("serverId", .text).notNull().references("servers", onDelete: .cascade)
                t.column("share", .text).notNull()
                t.column("path", .text).notNull()
                t.column("name", .text).notNull()
                t.column("size", .integer).notNull()
                t.column("modified", .datetime).notNull()
                t.column("localPath", .text).notNull()
                t.column("savedAt", .datetime).notNull()
                t.uniqueKey(["serverId", "share", "path"])
            }
            try db.create(table: "transfers") { t in
                t.primaryKey("id", .text)
                t.column("title", .text).notNull()
                t.column("detail", .text).notNull()
                t.column("ok", .boolean).notNull()
                t.column("bytes", .integer).notNull()
                t.column("finishedAt", .datetime).notNull()
            }
        }
        m.registerMigration("v4") { db in
            try db.create(table: "positions") { t in
                t.primaryKey("key", .text)
                t.column("positionMs", .integer).notNull()
                t.column("durationMs", .integer).notNull()
                t.column("updatedAt", .datetime).notNull()
            }
        }
        m.registerMigration("v5") { db in
            try db.alter(table: "offline") { t in
                t.add(column: "root", .text)
            }
        }
        m.registerMigration("v6") { db in
            try db.create(table: "playlists") { t in
                t.column("serverId", .text).notNull().indexed().references("servers", onDelete: .cascade)
                t.column("share", .text).notNull()
                t.column("path", .text).notNull()
                t.column("name", .text).notNull()
                t.column("count", .integer).notNull()
                t.column("openedAt", .datetime).notNull()
                t.primaryKey(["serverId", "share", "path"])
            }
        }
        m.registerMigration("v7") { db in
            try db.create(table: "favorite_songs") { t in
                t.column("serverId", .text).notNull().indexed().references("servers", onDelete: .cascade)
                t.column("share", .text).notNull()
                t.column("path", .text).notNull()
                t.column("title", .text).notNull()
                t.column("artist", .text).notNull().defaults(to: "")
                t.column("album", .text).notNull().defaults(to: "")
                t.column("cover", .text)
                t.column("size", .integer).notNull().defaults(to: 0)
                t.column("addedAt", .datetime).notNull()
                t.primaryKey(["serverId", "share", "path"])
            }
        }
        m.registerMigration("v8") { db in
            try db.create(table: "local_playlists") { t in
                t.primaryKey("id", .text)
                t.column("name", .text).notNull()
                t.column("items", .text).notNull()
                t.column("count", .integer).notNull()
                t.column("updatedAt", .datetime).notNull()
            }
        }
        m.registerMigration("v9") { db in
            try db.create(table: "books") { t in
                t.column("serverId", .text).notNull().indexed().references("servers", onDelete: .cascade)
                t.column("share", .text).notNull()
                t.column("path", .text).notNull()
                t.column("title", .text).notNull()
                t.column("author", .text).notNull().defaults(to: "")
                t.column("cover", .text)
                t.column("size", .integer).notNull().defaults(to: 0)
                t.column("position", .double).notNull().defaults(to: 0)
                t.column("duration", .double).notNull().defaults(to: 0)
                t.column("speed", .double).notNull().defaults(to: 1)
                t.column("updatedAt", .datetime).notNull()
                t.primaryKey(["serverId", "share", "path"])
            }
        }
        return m
    }

    static func open(at url: URL?) throws -> DatabaseQueue {
        var config = Configuration()
        config.foreignKeysEnabled = true
        let queue: DatabaseQueue
        if let url {
            try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            queue = try DatabaseQueue(path: url.path, configuration: config)
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            var u = url
            try? u.setResourceValues(values)
        } else {
            queue = try DatabaseQueue(configuration: config)
        }
        try migrator().migrate(queue)
        return queue
    }

    static var defaultURL: URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("Mountpoint/mountpoint.sqlite")
    }
}
