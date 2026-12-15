package com.gv.soquyetdinh.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class PersonDocStats(
    val personId: Long,
    val docCount: Int,
    val totalPages: Int
)

@Dao
interface DocumentDao {

    @Query("SELECT personId, COUNT(*) AS docCount, COALESCE(SUM(pageCount), 0) AS totalPages FROM documents GROUP BY personId")
    fun observeAllStats(): Flow<List<PersonDocStats>>

    @Query("SELECT * FROM documents WHERE personId = :personId ORDER BY orderIndex ASC, createdAt ASC")
    fun observeByPerson(personId: Long): Flow<List<SqdDocument>>

    @Query("SELECT * FROM documents WHERE personId = :personId ORDER BY orderIndex ASC, createdAt ASC")
    suspend fun getByPerson(personId: Long): List<SqdDocument>

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun getById(id: Long): SqdDocument?

    @Insert
    suspend fun insert(document: SqdDocument): Long

    @Update
    suspend fun update(document: SqdDocument)

    @Update
    suspend fun updateAll(documents: List<SqdDocument>)

    @Delete
    suspend fun delete(document: SqdDocument)

    @Query("SELECT COALESCE(MAX(orderIndex), -1) FROM documents WHERE personId = :personId")
    suspend fun maxOrderIndex(personId: Long): Int
}