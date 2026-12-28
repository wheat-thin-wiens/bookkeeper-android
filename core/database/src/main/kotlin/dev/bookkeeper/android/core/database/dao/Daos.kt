package dev.bookkeeper.android.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import dev.bookkeeper.android.core.database.entity.AnnotationEntity
import dev.bookkeeper.android.core.database.entity.BookEntity
import dev.bookkeeper.android.core.database.entity.BookmarkEntity
import dev.bookkeeper.android.core.database.entity.DownloadedFileEntity
import dev.bookkeeper.android.core.database.entity.ReadingProgressEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY sortTitle COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE id = :bookId")
    fun observeById(bookId: String): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE id = :bookId")
    suspend fun getById(bookId: String): BookEntity?

    @Query(
        """
        SELECT * FROM books
        WHERE title LIKE '%' || :query || '%'
           OR authorsSummary LIKE '%' || :query || '%'
           OR tagsSummary LIKE '%' || :query || '%'
        ORDER BY sortTitle COLLATE NOCASE ASC
        """
    )
    fun searchLocal(query: String): Flow<List<BookEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(books: List<BookEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(book: BookEntity)

    @Query("DELETE FROM books WHERE id = :bookId")
    suspend fun deleteById(bookId: String)

    @Query("DELETE FROM books")
    suspend fun clearAll()
}

@Dao
interface DownloadedFileDao {
    @Query("SELECT * FROM downloaded_files")
    fun observeAll(): Flow<List<DownloadedFileEntity>>

    @Query("SELECT * FROM downloaded_files WHERE bookId = :bookId")
    fun observeByBookId(bookId: String): Flow<DownloadedFileEntity?>

    @Query("SELECT * FROM downloaded_files WHERE bookId = :bookId")
    suspend fun getByBookId(bookId: String): DownloadedFileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(file: DownloadedFileEntity)

    @Query("DELETE FROM downloaded_files WHERE bookId = :bookId")
    suspend fun deleteByBookId(bookId: String)

    @Query("DELETE FROM downloaded_files")
    suspend fun clearAll()
}

@Dao
interface ReadingProgressDao {
    @Query("SELECT * FROM reading_progress ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ReadingProgressEntity>>

    @Query("SELECT * FROM reading_progress WHERE bookId = :bookId")
    fun observeByBookId(bookId: String): Flow<ReadingProgressEntity?>

    @Query("SELECT * FROM reading_progress WHERE bookId = :bookId")
    suspend fun getByBookId(bookId: String): ReadingProgressEntity?

    @Query("SELECT * FROM reading_progress WHERE pendingSync = 1")
    suspend fun getPendingSync(): List<ReadingProgressEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(progress: ReadingProgressEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ReadingProgressEntity>)

    @Query("UPDATE reading_progress SET pendingSync = 0 WHERE bookId = :bookId")
    suspend fun markSynced(bookId: String)

    @Query("DELETE FROM reading_progress WHERE bookId = :bookId")
    suspend fun deleteByBookId(bookId: String)

    @Query("DELETE FROM reading_progress")
    suspend fun clearAll()
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId AND pendingDelete = 0 ORDER BY page ASC, createdAt ASC")
    fun observeByBookId(bookId: String): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE pendingSync = 1 OR pendingDelete = 1")
    suspend fun getPendingOperations(): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(bookmark: BookmarkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(bookmarks: List<BookmarkEntity>)

    @Query("UPDATE bookmarks SET pendingDelete = 1, pendingSync = 0 WHERE id = :id")
    suspend fun markForDelete(id: String)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM bookmarks WHERE bookId = :bookId AND pendingSync = 0 AND pendingDelete = 0")
    suspend fun clearSyncedForBook(bookId: String)

    @Query("DELETE FROM bookmarks WHERE bookId = :bookId")
    suspend fun deleteAllForBook(bookId: String)

    @Query("DELETE FROM bookmarks")
    suspend fun clearAll()
}

@Dao
interface AnnotationDao {
    @Query("SELECT * FROM annotations WHERE bookId = :bookId AND pendingDelete = 0 ORDER BY page ASC, createdAt ASC")
    fun observeByBookId(bookId: String): Flow<List<AnnotationEntity>>

    @Query("SELECT * FROM annotations WHERE pendingSync = 1 OR pendingDelete = 1")
    suspend fun getPendingOperations(): List<AnnotationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(annotation: AnnotationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(annotations: List<AnnotationEntity>)

    @Query("UPDATE annotations SET pendingDelete = 1, pendingSync = 0 WHERE id = :id")
    suspend fun markForDelete(id: String)

    @Query("DELETE FROM annotations WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM annotations WHERE bookId = :bookId AND pendingSync = 0 AND pendingDelete = 0")
    suspend fun clearSyncedForBook(bookId: String)

    @Query("DELETE FROM annotations WHERE bookId = :bookId")
    suspend fun deleteAllForBook(bookId: String)

    @Query("DELETE FROM annotations")
    suspend fun clearAll()
}
