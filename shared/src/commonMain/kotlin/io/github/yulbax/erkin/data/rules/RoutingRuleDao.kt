package io.github.yulbax.erkin.data.rules

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RoutingRuleDao {

    @Query("SELECT * FROM routing_rules WHERE type = :type ORDER BY profileId, position, id")
    fun observeOfType(type: String): Flow<List<RoutingRuleEntity>>

    @Insert
    suspend fun insert(rule: RoutingRuleEntity): Long

    @Insert
    suspend fun insertAll(rules: List<RoutingRuleEntity>)

    @Update
    suspend fun update(rule: RoutingRuleEntity)

    @Delete
    suspend fun deleteMany(rules: List<RoutingRuleEntity>)

    @Query("UPDATE routing_rules SET app = :to WHERE profileId = :profileId AND app IN (:from)")
    suspend fun moveApp(profileId: Long, from: List<String>, to: String)

    @Query("SELECT COALESCE(MAX(position), 0) FROM routing_rules WHERE profileId = :profileId")
    suspend fun lastPosition(profileId: Long): Int

    @Transaction
    suspend fun append(profileId: Long, rule: RoutingRuleEntity): Long =
        insert(rule.copy(profileId = profileId, position = lastPosition(profileId) + 1))

    @Query("UPDATE routing_rules SET position = :position WHERE id = :id")
    suspend fun updatePosition(id: Long, position: Int)

    @Transaction
    suspend fun reorder(ids: List<Long>) {
        ids.forEachIndexed { index, id -> updatePosition(id, index + 1) }
    }
}
