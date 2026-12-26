package com.ayato.notes.data

import android.content.Context
import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.AndroidSQLiteDriver
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val title: String,
    val body: String,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "created_at")
    val createdAt: Long
)

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY updated_at DESC, id DESC")
    fun observeAll(): Flow<List<NoteEntity>>

    @Query(
        """
        SELECT * FROM notes
        WHERE title LIKE '%' || :term || '%' ESCAPE '\'
            OR body LIKE '%' || :term || '%' ESCAPE '\'
        ORDER BY updated_at DESC, id DESC
        """
    )
    fun search(term: String): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): NoteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(note: NoteEntity): Long

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Database(entities = [NoteEntity::class], version = 1, exportSchema = true)
abstract class NotesDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao
}

data class Note(
    val id: Long? = null,
    val title: String,
    val body: String,
    val updatedAt: Long,
    val createdAt: Long
)

interface NotesRepository {
    fun observeAll(): Flow<List<Note>>
    fun search(term: String): Flow<List<Note>>
    suspend fun getById(id: Long): Note?
    suspend fun upsert(note: Note): Note
    suspend fun deleteById(id: Long)
}

class RoomNotesRepository(private val dao: NoteDao) : NotesRepository {
    override fun observeAll(): Flow<List<Note>> = dao.observeAll().map { rows -> rows.map(NoteEntity::toNote) }

    override fun search(term: String): Flow<List<Note>> =
        if (term.isBlank()) {
            kotlinx.coroutines.flow.flowOf(emptyList())
        } else {
            dao.search(escapeSqlLikeTerm(term.trim())).map { rows -> rows.map(NoteEntity::toNote) }
        }

    override suspend fun getById(id: Long): Note? = dao.getById(id)?.toNote()

    override suspend fun upsert(note: Note): Note {
        val row = note.toEntity()
        val id = dao.upsert(row)
        return row.copy(id = id).toNote()
    }

    override suspend fun deleteById(id: Long) = dao.deleteById(id)
}

internal fun escapeSqlLikeTerm(term: String): String =
    term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

private fun NoteEntity.toNote() = Note(
    id = id,
    title = title,
    body = body,
    updatedAt = updatedAt,
    createdAt = createdAt
)

private fun Note.toEntity() = NoteEntity(
    id = id ?: 0,
    title = title,
    body = body,
    updatedAt = updatedAt,
    createdAt = createdAt
)

class NotesApplication : android.app.Application() {
    val repository: NotesRepository by lazy {
        val database = Room.databaseBuilder<NotesDatabase>(applicationContext, "ayato-notes.db")
            .setDriver(AndroidSQLiteDriver())
            .build()
        RoomNotesRepository(database.noteDao())
    }
}
