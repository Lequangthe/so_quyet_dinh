package com.gv.soquyetdinh.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PersonDao {

    @Query("SELECT * FROM persons ORDER BY orderIndex ASC, createdAt ASC, id ASC")
    fun observeAll(): Flow<List<Person>>

    @Query("SELECT * FROM persons ORDER BY orderIndex ASC, createdAt ASC, id ASC")
    suspend fun getAll(): List<Person>

    @Query("SELECT COALESCE(MAX(orderIndex), -1) FROM persons")
    suspend fun maxOrderIndex(): Int

    @Query("SELECT * FROM persons WHERE id = :id")
    fun observeById(id: Long): Flow<Person?>

    @Query("SELECT * FROM persons WHERE id = :id")
    suspend fun getById(id: Long): Person?

    @Insert
    suspend fun insert(person: Person): Long

    @Update
    suspend fun update(person: Person)

    @Delete
    suspend fun delete(person: Person)

    @Query("DELETE FROM persons")
    suspend fun deleteAll()
}