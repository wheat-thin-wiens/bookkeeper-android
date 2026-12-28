package dev.bookkeeper.android.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val id: String,
    val title: String,
    val sortTitle: String,
    val subtitle: String? = null,
    val description: String? = null,
    val publisher: String? = null,
    val publishedDate: String? = null,
    val language: String? = null,
    val isbn10: String? = null,
    val isbn13: String? = null,
    val seriesId: String? = null,
    val seriesName: String? = null,
    val seriesIndex: Double? = null,
    val hasCover: Boolean = false,
    val authorsSummary: String = "",
    val authorSortName: String = "",
    val tagsSummary: String = "",
    val primaryFileId: String? = null,
    val primaryFileSha256: String? = null,
    val primaryFileFormat: String? = null,
    val primaryFileSizeBytes: Long? = null,
    val primaryFilePageCount: Int? = null,
    val primaryFileName: String? = null,
    val createdAt: String = "",
    val updatedAt: String = "",
)

@Entity(tableName = "downloaded_files")
data class DownloadedFileEntity(
    @PrimaryKey val bookId: String,
    val fileId: String,
    val sha256: String,
    val format: String,
    val sizeBytes: Long,
    val localPath: String,
    val etag: String? = null,
    val downloadedAtEpochMs: Long,
)

@Entity(tableName = "reading_progress")
data class ReadingProgressEntity(
    @PrimaryKey val bookId: String,
    val location: String,
    val page: Int? = null,
    val progress: Float,
    val status: String,
    val updatedAt: String,
    val pendingSync: Boolean = false,
)

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val location: String,
    val page: Int? = null,
    val label: String? = null,
    val createdAt: String,
    val pendingSync: Boolean = false,
    val pendingDelete: Boolean = false,
)

@Serializable
data class NormalizedRect(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
)

@Entity(tableName = "annotations")
data class AnnotationEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val location: String,
    val page: Int? = null,
    val quote: String? = null,
    val note: String? = null,
    val color: String = "yellow",
    val rectsJson: String? = null,
    val source: String = "user",
    val createdAt: String,
    val updatedAt: String,
    val pendingSync: Boolean = false,
    val pendingDelete: Boolean = false,
)
