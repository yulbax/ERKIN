package io.github.yulbax.erkin.data.catalog

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "catalog_sets")
data class CatalogSetEntity(
    @PrimaryKey val id: String,
    val addedAt: Long
)

@Dao
interface CatalogSetDao {

    @Query("SELECT id FROM catalog_sets ORDER BY addedAt, id")
    fun observeIds(): Flow<List<String>>

    @Query("SELECT id FROM catalog_sets ORDER BY addedAt, id")
    suspend fun ids(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(set: CatalogSetEntity)

    @Query("DELETE FROM catalog_sets WHERE id = :id")
    suspend fun delete(id: String)
}
