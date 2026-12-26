package cloud.wafflecommons.pixelbrainreader.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import cloud.wafflecommons.pixelbrainreader.data.local.entity.FileEntity
import kotlinx.coroutines.flow.Flow

@Dao
abstract class FileDao {
    // FIX applied for Root Path:
    // If parentPath is empty, we check for paths with NO slashes (top level).
    // If parentPath is NOT empty, we use the LIKE clause for children.
    // NOTE: SQLite 'GLOB' could be used for case-sensitive matching, but here we use conditional logic.
    @Query("SELECT * FROM files WHERE (:parentPath = '' AND path NOT LIKE '%/%') OR (:parentPath != '' AND path LIKE :parentPath || '/%' AND path NOT LIKE :parentPath || '/%/%')")
    abstract fun getFiles(parentPath: String): Flow<List<FileEntity>>

    @Query("SELECT * FROM files")
    abstract fun getAllFiles(): Flow<List<FileEntity>>

    /** Name/path matches (folders and attachments included); note bodies go through the full-text index. */
    @Query("SELECT * FROM files WHERE name LIKE '%' || :query || '%' ESCAPE '\\' ORDER BY type = 'file', name LIMIT :limit")
    abstract suspend fun searchByName(query: String, limit: Int): List<FileEntity>

    @Query("SELECT * FROM files WHERE path IN (:paths)")
    abstract suspend fun getFilesByPaths(paths: List<String>): List<FileEntity>

    @androidx.room.Upsert
    abstract suspend fun insertAll(files: List<FileEntity>)

    @androidx.room.Upsert
    abstract suspend fun insertFile(file: FileEntity)

    @Query("SELECT * FROM files WHERE path = :path")
    abstract suspend fun getFile(path: String): FileEntity?

    @Query("UPDATE files SET isDirty = :isDirty WHERE path = :path")
    abstract suspend fun markFileAsDirty(path: String, isDirty: Boolean)

    @Query("SELECT * FROM files WHERE isDirty = 1")
    abstract suspend fun getDirtyFiles(): List<FileEntity>

    @Query("DELETE FROM files WHERE (:parentPath = '' AND path NOT LIKE '%/%') OR (:parentPath != '' AND path LIKE :parentPath || '/%' AND path NOT LIKE :parentPath || '/%/%')")
    abstract suspend fun deleteFilesByParent(parentPath: String)

    @Query("DELETE FROM files WHERE path = :path")
    abstract suspend fun deleteFile(path: String)

    @Query("DELETE FROM files")
    abstract suspend fun clearAll()

    /**
     * Get all descendants for recursive operations.
     * Matches path like 'folder/%'
     */
    @Query("SELECT * FROM files WHERE path LIKE :parentPath || '/%'")
    abstract suspend fun getDescendants(parentPath: String): List<FileEntity>

    @Query("SELECT path FROM files WHERE type = 'dir'")
    abstract suspend fun getAllFolderPaths(): List<String>

    /**
     * Authoritative Sync (Purge & Replace)
     * Executed as a single transaction.
     */
    @androidx.room.Transaction
    open suspend fun replaceFolderContent(path: String, newFiles: List<FileEntity>) {
        deleteFilesByParent(path)
        insertAll(newFiles)
    }

    @Query("SELECT path FROM files")
    abstract suspend fun getAllPaths(): List<String>

    /** Every file's path, the folders left out (15.0's MV: what a link can find). */
    @Query("SELECT path FROM files WHERE type = 'file'")
    abstract suspend fun getFilePaths(): List<String>

    @Query("DELETE FROM files WHERE path IN (:paths)")
    abstract suspend fun deleteFiles(paths: List<String>)

    @Query("SELECT path, sha FROM files")
    abstract suspend fun getAllFileShas(): List<FileShaTuple>

    /**
     * Snapshot of the fingerprint columns needed by the reindex delta logic.
     * Lets us decide "REPLACE row vs. UPDATE mtime vs. skip" without loading
     * tags/metadata blobs we never read in the scan path.
     */
    @Query("SELECT path, sha, localModifiedTimestamp FROM files")
    abstract suspend fun getAllFileFingerprints(): List<FileFingerprintTuple>

    @Query("SELECT COUNT(*) > 0 FROM files WHERE path = :path")
    abstract suspend fun exists(path: String): Boolean

    /**
     * Backfill query for RAG indexing. Returns every markdown file row
     * (both public `.md` and private `.md.enc`) that has no corresponding
     * row in the embeddings table — i.e. files the IndexingWorker has never
     * embedded (or that lost their embeddings to a destructive Room migration
     * or to the FK CASCADE wipe path). The delta scan ignores these because
     * their lastModified() is older than lastIndexTime; this query is what
     * lets the worker heal a cold embeddings table.
     */
    @Query(
        "SELECT * FROM files " +
            "WHERE type = 'file' " +
            "AND (path LIKE '%.md' OR path LIKE '%.md.enc') " +
            "AND path NOT IN (SELECT DISTINCT fileId FROM embeddings)"
    )
    abstract suspend fun getFilesWithoutEmbeddings(): List<FileEntity>

    /**
     * The notes the indexer must visit: no embedding at all, or one passage older than the note's
     * file — modified since, marked stale by a content change, or kept pending (-1) by a run that
     * stopped before the note was done. A note is current only when ALL its passages are (MIN).
     */
    @Query(
        """
        SELECT f.* FROM files f
        WHERE f.type = 'file'
          AND (f.path LIKE '%.md' OR f.path LIKE '%.md.enc')
          AND (
            f.path NOT IN (SELECT DISTINCT fileId FROM embeddings)
            OR COALESCE(f.localModifiedTimestamp, 0) > (SELECT COALESCE(MIN(e.lastUpdated), -1) FROM embeddings e WHERE e.fileId = f.path)
          )
        """
    )
    abstract suspend fun getFilesNeedingEmbeddings(): List<FileEntity>

    /**
     * Refresh the stored mtime for a file whose content fingerprint matched
     * but whose on-disk mtime drifted (e.g. after a `git pull` that rewrote
     * the file with identical content). UPDATE — not REPLACE — so the FK
     * CASCADE on EmbeddingEntity does NOT fire and the existing embeddings
     * are preserved. Wiping them here would re-trigger a full re-embed cycle.
     */
    @Query("UPDATE files SET localModifiedTimestamp = :mtime WHERE path = :path")
    abstract suspend fun updateMtime(path: String, mtime: Long)

    @Query("SELECT COUNT(*) > 0 FROM files WHERE path = :path")
    abstract fun existsBlocking(path: String): Boolean

    /**
     * Changes as the files from [fromPath] to before [toPath] do (v14, WO2: the watch's Work glance follows
     * the projects' notes): their count and modification times, from the small `files` rows over a key
     * range. Never the notes' text, which Room would read again at every save anywhere in the vault.
     */
    @Query(
        "SELECT COUNT(*) || ':' || COALESCE(MAX(localModifiedTimestamp), 0) || ':' || " +
            "COALESCE(SUM(localModifiedTimestamp), 0) FROM files WHERE path >= :fromPath AND path < :toPath"
    )
    abstract fun signatureBetweenFlow(fromPath: String, toPath: String): Flow<String>

    /** As [signatureBetweenFlow], for every note and nothing else (15.0: what's due on the watch): a JSON file the app writes doesn't move it. */
    @Query(
        "SELECT COUNT(*) || ':' || COALESCE(MAX(localModifiedTimestamp), 0) || ':' || " +
            "COALESCE(SUM(localModifiedTimestamp), 0) FROM files WHERE path LIKE '%.md'"
    )
    abstract fun notesSignatureFlow(): Flow<String>

    /** One file's row as a signature ("0:0" while no scan has seen it): it moves when a scan finds the file changed. */
    @Query("SELECT COUNT(*) || ':' || COALESCE(MAX(localModifiedTimestamp), 0) FROM files WHERE path = :path")
    abstract fun signatureOfFlow(path: String): Flow<String>
}

data class FileShaTuple(
    @androidx.room.ColumnInfo(name = "path") val path: String,
    @androidx.room.ColumnInfo(name = "sha") val sha: String?
)

data class FileFingerprintTuple(
    @androidx.room.ColumnInfo(name = "path") val path: String,
    @androidx.room.ColumnInfo(name = "sha") val sha: String?,
    @androidx.room.ColumnInfo(name = "localModifiedTimestamp") val localModifiedTimestamp: Long?
)
