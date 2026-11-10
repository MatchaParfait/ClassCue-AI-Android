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
    @ColumnInfo(defaultValue = "'video/mp4'") val mime: String = "video/mp4",
    @ColumnInfo(defaultValue = "''") val transcriptionModel: String = ""
)
@Entity(tableName = "folders", indices = [Index("parentId")])
data class FolderRow(@PrimaryKey val id: String, val name: String, val parentId: String?)
@Entity(tableName = "subtitles", primaryKeys = ["videoId", "segmentId"], indices = [Index(value = ["videoId", "startMs"])])
data class SubtitleRow(val videoId: String, val segmentId: Int, val startMs: Long, val endMs: Long, val text: String, val wordsJson: String)
@Entity(tableName = "markers", indices = [Index("videoId")])
data class MarkerRow(@PrimaryKey val id: String, val videoId: String, val payload: String, val excluded: Boolean = false,
    @ColumnInfo(defaultValue = "''") val syncId: String = "",
    @ColumnInfo(defaultValue = "'analysis'") val origin: String = "analysis")
@Entity(tableName = "schemes", primaryKeys = ["videoId", "mode"])
data class SchemeRow(val videoId: String, val mode: String, val name: String, val revision: Int,
    @ColumnInfo(defaultValue = "''") val syncMode: String = "")
@Entity(tableName = "receipts")
data class ReceiptRow(@PrimaryKey val videoId: String, val packageHash: String,
    @ColumnInfo(defaultValue = "''") val durationDiagnostics: String = "")
@Entity(tableName = "transfer_commits", primaryKeys = ["taskId", "itemHash"])
data class LinkCommitRow(val taskId: String, val itemHash: String, val videoId: String, val subtitleCount: Int, val markerCount: Int)
@Entity(tableName = "study_sync_bases", primaryKeys = ["peerId", "videoId"])
data class SyncBaseRow(val peerId: String, val videoId: String, val document: String)
@Entity(tableName = "study_sync_receipts", indices = [Index("videoId")])
data class SyncReceiptRow(@PrimaryKey val id: String, val peerId: String, val videoId: String,
    val requestDigest: String, val document: String)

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
    @Query("SELECT * FROM subtitles WHERE videoId=:id AND startMs<=:time AND endMs>:time ORDER BY startMs,segmentId LIMIT 1") fun subtitleAt(id: String, time: Long): SubtitleRow?
    @Query("SELECT * FROM subtitles WHERE text LIKE :query ESCAPE '\\' ORDER BY videoId,startMs LIMIT :limit OFFSET :offset") fun searchSubtitles(query: String, offset: Int, limit: Int): List<SubtitleRow>
    @Query("DELETE FROM subtitles WHERE videoId=:id") fun deleteSubtitles(id: String)
    @Insert fun addMarkers(rows: List<MarkerRow>)
    @Query("SELECT * FROM markers WHERE videoId=:id") fun markers(id: String): List<MarkerRow>
    @Query("SELECT * FROM markers") fun allMarkers(): List<MarkerRow>
    @Query("SELECT * FROM markers WHERE id=:id") fun marker(id: String): MarkerRow?
    @Update fun updateMarker(row: MarkerRow)
    @Query("DELETE FROM markers WHERE videoId=:id") fun deleteMarkers(id: String)
    @Insert fun addSchemes(rows: List<SchemeRow>)
    @Update fun updateScheme(row: SchemeRow)
    @Query("SELECT * FROM schemes WHERE videoId=:id") fun schemes(id: String): List<SchemeRow>
    @Query("DELETE FROM schemes WHERE videoId=:id") fun deleteSchemes(id: String)
    @Insert fun addReceipt(row: ReceiptRow)
    @Query("SELECT * FROM receipts WHERE videoId=:id") fun receipt(id: String): ReceiptRow?
    @Query("DELETE FROM receipts WHERE videoId=:id") fun deleteReceipt(id: String)
    @Query("SELECT * FROM transfer_commits WHERE taskId=:task AND itemHash=:hash") fun transferCommit(task: String, hash: String): LinkCommitRow?
    @Insert fun addTransferCommit(row: LinkCommitRow)
    @Query("SELECT * FROM study_sync_bases WHERE peerId=:peer AND videoId=:video") fun syncBase(peer: String, video: String): SyncBaseRow?
    @Query("SELECT * FROM study_sync_bases WHERE videoId=:video") fun syncBases(video: String): List<SyncBaseRow>
    @Insert(onConflict = OnConflictStrategy.REPLACE) fun saveSyncBase(row: SyncBaseRow)
    @Query("SELECT * FROM study_sync_receipts WHERE id=:id") fun syncReceipt(id: String): SyncReceiptRow?
    @Insert fun addSyncReceipt(row: SyncReceiptRow)
    @Query("DELETE FROM study_sync_bases WHERE videoId=:video") fun deleteSyncBases(video: String)
    @Query("DELETE FROM study_sync_receipts WHERE videoId=:video") fun deleteSyncReceipts(video: String)
    @Query("UPDATE videos SET positionMs=MIN(MAX(0,:position),durationMs) WHERE id=:id") fun savePosition(id: String, position: Long)
}

@Database(entities = [VideoRow::class, FolderRow::class, SubtitleRow::class, MarkerRow::class, SchemeRow::class, ReceiptRow::class, LinkCommitRow::class, SyncBaseRow::class, SyncReceiptRow::class], version = 6, exportSchema = true)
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
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE videos ADD COLUMN transcriptionModel TEXT NOT NULL DEFAULT ''")
            }
        }
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS transfer_commits (taskId TEXT NOT NULL,itemHash TEXT NOT NULL,videoId TEXT NOT NULL,subtitleCount INTEGER NOT NULL,markerCount INTEGER NOT NULL,PRIMARY KEY(taskId,itemHash))")
            }
        }
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE markers ADD COLUMN syncId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE markers ADD COLUMN origin TEXT NOT NULL DEFAULT 'analysis'")
                db.execSQL("ALTER TABLE schemes ADD COLUMN syncMode TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE TABLE study_sync_bases (peerId TEXT NOT NULL,videoId TEXT NOT NULL,document TEXT NOT NULL,PRIMARY KEY(peerId,videoId))")
                db.execSQL("CREATE TABLE study_sync_receipts (id TEXT NOT NULL PRIMARY KEY,peerId TEXT NOT NULL,videoId TEXT NOT NULL,requestDigest TEXT NOT NULL,document TEXT NOT NULL)")
                db.execSQL("CREATE INDEX index_study_sync_receipts_videoId ON study_sync_receipts(videoId)")
            }
        }
        @Volatile private var instance: LibraryDatabase? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, LibraryDatabase::class.java, "classcue-library.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6).build().also { instance = it }
        }
    }
}
