package io.github.yulbax.erkin.data.server

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

private const val ACTIVE_MAIN = "(SELECT mainServerId FROM profiles WHERE active = 1)"

const val SYNC_REMEMBERED_SQL =
    "UPDATE server_groups SET currentId = " +
        "(SELECT id FROM servers WHERE groupId = server_groups.id ORDER BY id = $ACTIVE_MAIN DESC, hidden, position, id LIMIT 1) " +
        "WHERE currentId IS NULL " +
        "OR currentId NOT IN (SELECT id FROM servers WHERE groupId = server_groups.id AND hidden = 0) " +
        "OR EXISTS (SELECT 1 FROM servers WHERE groupId = server_groups.id AND id = $ACTIVE_MAIN AND id != server_groups.currentId)"

@Dao
interface ServerGroupDao {

    @Query("SELECT * FROM server_groups")
    fun observeAll(): Flow<List<ServerGroupEntity>>

    @Query("SELECT * FROM server_groups")
    suspend fun getAll(): List<ServerGroupEntity>

    @Query("SELECT * FROM server_groups WHERE id = :id")
    suspend fun get(id: Long): ServerGroupEntity?

    @Query("SELECT * FROM server_groups WHERE url = :url ORDER BY id")
    suspend fun findAll(url: String): List<ServerGroupEntity>

    @Insert
    suspend fun insert(group: ServerGroupEntity): Long

    @Update
    suspend fun update(group: ServerGroupEntity)

    @Query("UPDATE server_groups SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String?)

    @Query("UPDATE server_groups SET rulesEnabled = :enabled WHERE id = :id")
    suspend fun setRulesEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE server_groups SET wholeGroup = :whole WHERE id = :id")
    suspend fun setWholeGroup(id: Long, whole: Boolean)

    @Query("UPDATE server_groups SET currentId = :serverId WHERE id = :id")
    suspend fun updateCurrent(id: Long, serverId: Long)

    @Query(SYNC_REMEMBERED_SQL)
    suspend fun syncRemembered()

    @Query("DELETE FROM server_groups WHERE id NOT IN (SELECT groupId FROM servers WHERE groupId IS NOT NULL)")
    suspend fun deleteEmpty()
}
