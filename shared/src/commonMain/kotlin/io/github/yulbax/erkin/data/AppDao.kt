package io.github.yulbax.erkin.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {

    @Query("SELECT * FROM apps")
    fun observeAll(): Flow<List<AppEntity>>

    @Query("SELECT * FROM apps")
    suspend fun getAll(): List<AppEntity>

    @Upsert
    suspend fun upsert(apps: List<AppEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMissing(apps: List<AppEntity>)

    @Query("DELETE FROM apps WHERE packageName IN (:packageNames)")
    suspend fun delete(packageNames: List<String>)
}
