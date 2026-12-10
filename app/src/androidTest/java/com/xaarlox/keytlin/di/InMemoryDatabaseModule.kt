package com.xaarlox.keytlin.di

import android.content.Context
import androidx.room.Room
import com.xaarlox.keytlin.data.local.db.KeytlinDatabase
import com.xaarlox.keytlin.data.local.db.SyncStateDao
import com.xaarlox.keytlin.data.local.db.VaultDao
import dagger.Module
import dagger.Provides
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import javax.inject.Singleton

/**
 * Replaces [DatabaseModule] in every @HiltAndroidTest: each test starts with an empty
 * in-memory database, and the real vault on the phone (keytlin.db) is never touched
 */
@Module
@TestInstallIn(
    components = [SingletonComponent::class],
    replaces = [DatabaseModule::class]
)
object InMemoryDatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): KeytlinDatabase =
        Room.inMemoryDatabaseBuilder(context, KeytlinDatabase::class.java).build()

    @Provides
    fun provideVaultDao(database: KeytlinDatabase): VaultDao = database.vaultDao()

    @Provides
    fun provideSyncStateDao(database: KeytlinDatabase): SyncStateDao = database.syncStateDao()
}