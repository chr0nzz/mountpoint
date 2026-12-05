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

@Database(entities = [Server::class, Favorite::class, Recent::class], version = 2, autoMigrations = [AutoMigration(from = 1, to = 2)])
abstract class AppDatabase : RoomDatabase() {
    abstract fun servers(): ServerDao
    abstract fun favorites(): FavoriteDao
    abstract fun recents(): RecentDao

    companion object {
        fun create(context: Context) = Room.databaseBuilder(context, AppDatabase::class.java, "mountpoint.db").build()
    }
}
