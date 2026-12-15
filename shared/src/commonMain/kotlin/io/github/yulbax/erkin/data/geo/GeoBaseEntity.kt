package io.github.yulbax.erkin.data.geo

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "geo_bases")
data class GeoBaseEntity(
    @PrimaryKey val base: String,
    val codes: String = "",
    val bytes: Long = 0,
    val etag: String? = null,
    val checkedAt: Long = 0,
    val failure: String? = null,
    val failureDetail: String? = null
)

@Dao
interface GeoBaseDao {
    @Query("SELECT * FROM geo_bases")
    fun observeAll(): Flow<List<GeoBaseEntity>>

    @Query("SELECT * FROM geo_bases WHERE base = :base")
    suspend fun get(base: String): GeoBaseEntity?

    @Upsert
    suspend fun upsert(base: GeoBaseEntity)
}
