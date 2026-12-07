package dev.xyzlab.mountpoint.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "servers")
data class Server(
    @PrimaryKey val id: String,
    val name: String,
    val host: String,
    val altHost: String = "",
    val port: Int = 445,
    val username: String = "",
    val domain: String = "",
    val share: String = "",
    val encrypt: Boolean = false,
    @ColumnInfo(defaultValue = "nas") val icon: String = "nas",
    val createdAt: Long = System.currentTimeMillis(),
) {
    val guest: Boolean get() = username.isBlank()
    val addresses: List<String> get() = listOf(host, altHost).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}

@Entity(tableName = "playlists", primaryKeys = ["serverId", "share", "path"], indices = [Index("serverId")])
data class PlaylistRef(
    val serverId: String,
    val share: String,
    val path: String,
    val name: String,
    val count: Int,
    val openedAt: Long = System.currentTimeMillis(),
) {
    val location get() = Location(serverId, share, path)
}

@Entity(tableName = "books", primaryKeys = ["serverId", "share", "path"], indices = [Index("serverId")])
data class BookProgress(
    val serverId: String,
    val share: String,
    val path: String,
    val title: String,
    val author: String = "",
    val art: String = "",
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val speed: Float = 1f,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val location get() = Location(serverId, share, path)
    val fraction get() = if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    val finished get() = durationMs > 0 && durationMs - positionMs < minOf(60_000L, durationMs / 50)
}

@Entity(tableName = "local_playlists")
data class LocalPlaylist(
    @PrimaryKey val id: String,
    val name: String,
    val items: String,
    val count: Int,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "favorite_songs", primaryKeys = ["serverId", "share", "path"], indices = [Index("serverId")])
data class FavoriteSong(
    val serverId: String,
    val share: String,
    val path: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val art: String = "",
    val addedAt: Long = System.currentTimeMillis(),
) {
    val location get() = Location(serverId, share, path)
}

@Entity(tableName = "favorites", indices = [Index("serverId")])
data class Favorite(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val serverId: String,
    val share: String,
    val path: String,
    val name: String,
) {
    val location get() = Location(serverId, share, path)
}

@Entity(tableName = "recents", indices = [Index(value = ["serverId", "share", "path"], unique = true)])
data class Recent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val serverId: String,
    val share: String,
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val openedAt: Long = System.currentTimeMillis(),
)

@Dao
interface ServerDao {
    @Query("SELECT * FROM servers ORDER BY createdAt")
    fun all(): Flow<List<Server>>

    @Query("SELECT * FROM servers WHERE id = :id")
    suspend fun get(id: String): Server?

    @Upsert
    suspend fun save(server: Server)

    @Query("DELETE FROM servers WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY openedAt DESC")
    fun all(): Flow<List<PlaylistRef>>

    @Upsert
    suspend fun save(playlist: PlaylistRef)

    @Query("DELETE FROM playlists WHERE serverId = :serverId AND share = :share AND path = :path")
    suspend fun remove(serverId: String, share: String, path: String)

    @Query("DELETE FROM playlists WHERE serverId = :serverId")
    suspend fun removeServer(serverId: String)
}

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY updatedAt DESC")
    fun all(): Flow<List<BookProgress>>

    @Query("SELECT * FROM books WHERE serverId = :serverId AND share = :share AND path = :path")
    suspend fun find(serverId: String, share: String, path: String): BookProgress?

    @Upsert
    suspend fun save(book: BookProgress)

    @Query("DELETE FROM books WHERE serverId = :serverId AND share = :share AND path = :path")
    suspend fun remove(serverId: String, share: String, path: String)

    @Query("DELETE FROM books WHERE serverId = :serverId")
    suspend fun removeServer(serverId: String)
}

@Dao
interface LocalPlaylistDao {
    @Query("SELECT * FROM local_playlists ORDER BY updatedAt DESC")
    fun all(): Flow<List<LocalPlaylist>>

    @Query("SELECT * FROM local_playlists WHERE id = :id")
    suspend fun get(id: String): LocalPlaylist?

    @Upsert
    suspend fun save(playlist: LocalPlaylist)

    @Query("DELETE FROM local_playlists WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface FavoriteSongDao {
    @Query("SELECT * FROM favorite_songs ORDER BY addedAt DESC")
    fun all(): Flow<List<FavoriteSong>>

    @Upsert
    suspend fun save(song: FavoriteSong)

    @Query("SELECT COUNT(*) FROM favorite_songs WHERE serverId = :serverId AND share = :share AND path = :path")
    suspend fun count(serverId: String, share: String, path: String): Int

    @Query("DELETE FROM favorite_songs WHERE serverId = :serverId AND share = :share AND path = :path")
    suspend fun remove(serverId: String, share: String, path: String)

    @Query("DELETE FROM favorite_songs WHERE serverId = :serverId")
    suspend fun removeServer(serverId: String)
}

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY name COLLATE NOCASE")
    fun all(): Flow<List<Favorite>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(favorite: Favorite)

    @Query("DELETE FROM favorites WHERE serverId = :serverId AND share = :share AND path = :path")
    suspend fun remove(serverId: String, share: String, path: String)

    @Query("DELETE FROM favorites WHERE serverId = :serverId")
    suspend fun removeServer(serverId: String)
}

@Dao
interface RecentDao {
    @Query("SELECT * FROM recents ORDER BY openedAt DESC LIMIT :limit")
    fun latest(limit: Int = 100): Flow<List<Recent>>

    @Upsert
    suspend fun touch(recent: Recent)

    @Query("SELECT * FROM recents WHERE serverId = :serverId AND share = :share AND path = :path")
    suspend fun find(serverId: String, share: String, path: String): Recent?

    @Query("DELETE FROM recents WHERE serverId = :serverId")
    suspend fun removeServer(serverId: String)

    @Query("DELETE FROM recents")
    suspend fun clear()
}

@Entity(tableName = "offline", indices = [Index(value = ["serverId", "share", "path"], unique = true)])
data class OfflineFile(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val serverId: String,
    val share: String,
    val path: String,
    val name: String,
    val size: Long,
    val modified: Long,
    val localPath: String,
    val savedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "NULL") val root: String? = null,
) {
    val location get() = Location(serverId, share, path)
}

@Entity(tableName = "transfers")
data class TransferRecord(
    @PrimaryKey val id: String,
    val title: String,
    val detail: String,
    val kind: String,
    val ok: Boolean,
    val message: String = "",
    val bytes: Long = 0,
    val finishedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "positions")
data class PlaybackPosition(
    @PrimaryKey val key: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Dao
interface PositionDao {
    @Query("SELECT * FROM positions WHERE `key` = :key")
    suspend fun get(key: String): PlaybackPosition?

    @Upsert
    suspend fun save(position: PlaybackPosition)

    @Query("DELETE FROM positions WHERE `key` = :key")
    suspend fun delete(key: String)
}

@Dao
interface OfflineDao {
    @Query("SELECT * FROM offline ORDER BY savedAt DESC")
    fun all(): Flow<List<OfflineFile>>

    @Query("SELECT * FROM offline WHERE serverId = :serverId AND share = :share AND path = :path")
    suspend fun find(serverId: String, share: String, path: String): OfflineFile?

    @Upsert
    suspend fun save(file: OfflineFile)

    @Query("SELECT * FROM offline")
    suspend fun list(): List<OfflineFile>

    @Query("DELETE FROM offline WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM offline WHERE serverId = :serverId")
    suspend fun forServer(serverId: String): List<OfflineFile>
}

@Dao
interface TransferDao {
    @Query("SELECT * FROM transfers ORDER BY finishedAt DESC LIMIT 50")
    fun recent(): Flow<List<TransferRecord>>

    @Upsert
    suspend fun save(record: TransferRecord)

    @Query("DELETE FROM transfers")
    suspend fun clear()
}

@Database(
    entities = [Server::class, Favorite::class, Recent::class, OfflineFile::class, TransferRecord::class, PlaybackPosition::class, PlaylistRef::class, FavoriteSong::class, LocalPlaylist::class, BookProgress::class],
    version = 9,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8), AutoMigration(from = 8, to = 9)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun servers(): ServerDao
    abstract fun favorites(): FavoriteDao
    abstract fun playlists(): PlaylistDao
    abstract fun favoriteSongs(): FavoriteSongDao
    abstract fun localPlaylists(): LocalPlaylistDao
    abstract fun books(): BookDao
    abstract fun recents(): RecentDao
    abstract fun offline(): OfflineDao
    abstract fun transfers(): TransferDao
    abstract fun positions(): PositionDao

    companion object {
        fun create(context: Context) = Room.databaseBuilder(context, AppDatabase::class.java, "mountpoint.db").build()
    }
}
