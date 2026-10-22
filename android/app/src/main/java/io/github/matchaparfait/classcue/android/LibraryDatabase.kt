package io.github.matchaparfait.classcue.android

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "videos", indices = [Index(value = ["hash"], unique = true), Index("folderId")])
data class VideoRow(
    @PrimaryKey val id: String, val name: String, val uri: String, val hash: String,
    val size: Long, val durationMs: Long, val addedAt: Long, val folderId: String?,
    val copied: Boolean, val subtitleCount: Int = 0, val markerCount: Int = 0,
    val positionMs: Long = 0, val thumbnail: Boolean = false,
    @ColumnInfo(defaultValue = "'video/mp4'") val mime: String = "video/mp4"
)
@Entity(tableName = "folders", indices = [Index("parentId")])
data class FolderRow(@PrimaryKey val id: String, val name: String, val parentId: String?)
@Entity(tableName = "subtitles", primaryKeys = ["videoId", "segmentId"], indices = [Index(value = ["videoId", "startMs"])])
data class SubtitleRow(val videoId: String, val segmentId: Int, val startMs: Long, val endMs: Long, val text: String, val wordsJson: String)
@Entity(tableName = "markers", indices = [Index("videoId")])
data class MarkerRow(@PrimaryKey val id: String, val videoId: String, val payload: String, val excluded: Boolean = false)
@Entity(tableName = "schemes", primaryKeys = ["videoId", "mode"])
data class SchemeRow(val videoId: String, val mode: String, val name: String, val revision: Int)
@Entity(tableName = "receipts")
data class ReceiptRow(@PrimaryKey val videoId: String, val packageHash: String,
    @ColumnInfo(defaultValue = "''") val durationDiagnostics: String = "")

@Dao
interface LibraryDao {
    @Query("SELECT * FROM videos ORDER BY addedAt DESC") fun videos(): List<VideoRow>
    @Query("SELECT * FROM videos WHERE id=:id") fun video(id: String): VideoRow?
    @Query("SELECT * FROM videos WHERE hash=:hash") fun byHash(hash: String): VideoRow?
    @Insert fun addVideo(row: VideoRow)
    @Update fun updateVideo(row: VideoRow)
    @Query("DELETE FROM videos WHERE id=:id") fun deleteVideo(id: String)
    @Query("SELECT * FROM folders ORDER BY name COLLATE NOCASE") fun folders(): List<FolderRow>
    @Query("SELECT * FROM folders WHERE id=:id") fun folder(id: String): FolderRow?
    @Insert fun addFolder(row: FolderRow)
    @Update fun updateFolder(row: FolderRow)
    @Query("DELETE FROM folders WHERE id=:id") fun deleteFolder(id: String)
    @Query("UPDATE videos SET folderId=:parentId WHERE folderId=:id") fun ungroupVideos(id: String, parentId: String?)
    @Query("UPDATE folders SET parentId=:parentId WHERE parentId=:id") fun ungroupFolders(id: String, parentId: String?)
    @Insert fun addSubtitles(rows: List<SubtitleRow>)
    @Query("SELECT * FROM subtitles WHERE videoId=:id ORDER BY startMs,segmentId LIMIT :limit OFFSET :offset") fun subtitles(id: String, offset: Int, limit: Int): List<SubtitleRow>
    @Query("SELECT * FROM subtitles WHERE text LIKE :query ESCAPE '\\' ORDER BY videoId,startMs LIMIT :limit OFFSET :offset") fun searchSubtitles(query: String, offset: Int, limit: Int): List<SubtitleRow>
    @Query("DELETE FROM subtitles WHERE videoId=:id") fun deleteSubtitles(id: String)
    @Insert fun addMarkers(rows: List<MarkerRow>)
    @Query("SELECT * FROM markers WHERE videoId=:id") fun markers(id: String): List<MarkerRow>
    @Query("SELECT * FROM markers") fun allMarkers(): List<MarkerRow>
    @Query("SELECT * FROM markers WHERE id=:id") fun marker(id: String): MarkerRow?
    @Update fun updateMarker(row: MarkerRow)
    @Query("DELETE FROM markers WHERE videoId=:id") fun deleteMarkers(id: String)
    @Insert fun addSchemes(rows: List<SchemeRow>)
    @Query("SELECT * FROM schemes WHERE videoId=:id") fun schemes(id: String): List<SchemeRow>
    @Query("DELETE FROM schemes WHERE videoId=:id") fun deleteSchemes(id: String)
    @Insert fun addReceipt(row: ReceiptRow)
    @Query("SELECT * FROM receipts WHERE videoId=:id") fun receipt(id: String): ReceiptRow?
    @Query("DELETE FROM receipts WHERE videoId=:id") fun deleteReceipt(id: String)
}

@Database(entities = [VideoRow::class, FolderRow::class, SubtitleRow::class, MarkerRow::class, SchemeRow::class, ReceiptRow::class], version = 3, exportSchema = true)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao
    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE videos ADD COLUMN mime TEXT NOT NULL DEFAULT 'video/mp4'")
            }
        }
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE receipts ADD COLUMN durationDiagnostics TEXT NOT NULL DEFAULT ''")
            }
        }
        @Volatile private var instance: LibraryDatabase? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, LibraryDatabase::class.java, "classcue-library.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { instance = it }
        }
    }
}
