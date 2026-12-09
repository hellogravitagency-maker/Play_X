package com.playx.player.jam.friends

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.playx.player.jam.crypto.JamIdentityStore
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(entities = [FriendEntity::class], version = 1, exportSchema = false)
abstract class FriendsDatabase : RoomDatabase() {
    abstract fun friendDao(): FriendDao

    companion object {
        private const val DB_NAME = "jam_friends.db"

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
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
