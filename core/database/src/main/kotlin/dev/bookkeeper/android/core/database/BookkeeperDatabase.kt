package dev.bookkeeper.android.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.bookkeeper.android.core.database.dao.AnnotationDao
import dev.bookkeeper.android.core.database.dao.BookDao
import dev.bookkeeper.android.core.database.dao.BookmarkDao
import dev.bookkeeper.android.core.database.dao.DownloadedFileDao
import dev.bookkeeper.android.core.database.dao.ReadingProgressDao
import dev.bookkeeper.android.core.database.entity.AnnotationEntity
import dev.bookkeeper.android.core.database.entity.BookEntity
import dev.bookkeeper.android.core.database.entity.BookmarkEntity
import dev.bookkeeper.android.core.database.entity.DownloadedFileEntity
import dev.bookkeeper.android.core.database.entity.ReadingProgressEntity
import javax.inject.Singleton

@Database(
    entities = [
        BookEntity::class,
        DownloadedFileEntity::class,
        ReadingProgressEntity::class,
        BookmarkEntity::class,
        AnnotationEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class BookkeeperDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun downloadedFileDao(): DownloadedFileDao
    abstract fun readingProgressDao(): ReadingProgressDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun annotationDao(): AnnotationDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN authorSortName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE books ADD COLUMN createdAt TEXT NOT NULL DEFAULT ''")
            }
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): BookkeeperDatabase =
        Room.databaseBuilder(
            context,
            BookkeeperDatabase::class.java,
            "bookkeeper.db",
        )
            .addMigrations(BookkeeperDatabase.MIGRATION_1_2)
            .build()

    @Provides fun provideBookDao(db: BookkeeperDatabase): BookDao = db.bookDao()
    @Provides fun provideDownloadedFileDao(db: BookkeeperDatabase): DownloadedFileDao = db.downloadedFileDao()
    @Provides fun provideReadingProgressDao(db: BookkeeperDatabase): ReadingProgressDao = db.readingProgressDao()
    @Provides fun provideBookmarkDao(db: BookkeeperDatabase): BookmarkDao = db.bookmarkDao()
    @Provides fun provideAnnotationDao(db: BookkeeperDatabase): AnnotationDao = db.annotationDao()
}
