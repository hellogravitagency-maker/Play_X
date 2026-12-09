package com.playx.player.jam.friends

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.playx.player.jam.crypto.JamIdentityStore
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [FriendEntity::class, FriendWatchHistoryEntity::class],
    version = 2,
    exportSchema = false
)
abstract class FriendsDatabase : RoomDatabase() {
    abstract fun friendDao(): FriendDao

    companion object {
        private const val DB_NAME = "jam_friends.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `friend_watch_history` (
                        `entryId` TEXT NOT NULL PRIMARY KEY,
                        `friendId` TEXT NOT NULL,
                        `videoTitle` TEXT NOT NULL,
                        `videoUri` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `watchedAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var instance: FriendsDatabase? = null

        fun getInstance(context: Context, identityStore: JamIdentityStore): FriendsDatabase {
            instance?.let { return it }
            synchronized(this) {
                instance?.let { return it }
                System.loadLibrary("sqlcipher")
                val passphrase = identityStore.getOrCreateDatabasePassphrase()
                val factory = SupportOpenHelperFactory(passphrase)
                return Room.databaseBuilder(
                    context.applicationContext,
                    FriendsDatabase::class.java,
                    DB_NAME
                )
                    .openHelperFactory(factory)
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
