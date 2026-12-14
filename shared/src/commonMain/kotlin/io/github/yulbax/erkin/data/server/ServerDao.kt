package io.github.yulbax.erkin.data.server

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ServerDao {

    @Query("SELECT * FROM servers ORDER BY position, id")
    fun observeAll(): Flow<List<ServerEntity>>

    @Query("SELECT * FROM servers ORDER BY position, id")
    suspend fun getAll(): List<ServerEntity>

    @Query("SELECT * FROM servers WHERE selected = 1 ORDER BY id LIMIT 1")
    fun observeSelected(): Flow<ServerEntity?>

    @Query("SELECT * FROM servers WHERE selected = 1 ORDER BY id LIMIT 1")
    suspend fun getSelected(): ServerEntity?

    @Insert
    suspend fun insert(server: ServerEntity): Long

    @Insert
    suspend fun insertAll(servers: List<ServerEntity>): List<Long>

    @Query("SELECT COALESCE(MAX(position), 0) FROM servers")
    suspend fun lastPosition(): Int

    @Transaction
    suspend fun append(server: ServerEntity): Long = insert(server.copy(position = lastPosition() + 1))

    @Transaction
    suspend fun appendAll(servers: List<ServerEntity>): List<Long> {
        val last = lastPosition()
        return insertAll(servers.mapIndexed { index, server -> server.copy(position = last + 1 + index) })
    }

    @Query("SELECT COALESCE(MAX(chainPosition), 0) FROM servers")
    suspend fun lastChainPosition(): Int

    @Transaction
    suspend fun appendChain(server: ServerEntity): Long =
        insert(server.copy(position = lastPosition() + 1, chainPosition = lastChainPosition() + 1))

    @Query("UPDATE servers SET chainPosition = :position WHERE id = :id")
    suspend fun updateChainPosition(id: Long, position: Int)

    @Transaction
    suspend fun reorderChains(ids: List<Long>) {
        ids.forEachIndexed { index, id -> updateChainPosition(id, index + 1) }
    }

    @Query("UPDATE servers SET position = :position WHERE id = :id")
    suspend fun updatePosition(id: Long, position: Int)

    @Transaction
    suspend fun reorder(ids: List<Long>) {
        ids.forEachIndexed { index, id -> updatePosition(id, index + 1) }
    }

    @Update
    suspend fun update(server: ServerEntity)

    @Query("UPDATE servers SET groupId = :groupId WHERE id IN (:ids)")
    suspend fun moveToGroup(ids: List<Long>, groupId: Long?)

    @Query("UPDATE servers SET hidden = :hidden WHERE id IN (:ids)")
    suspend fun setHidden(ids: List<Long>, hidden: Boolean)

    @Query("UPDATE servers SET name = :name WHERE id = :id")
    suspend fun updateName(id: Long, name: String)

    @Query("UPDATE servers SET name = :name, type = :type, link = :link, outboundJson = :outboundJson WHERE id = :id")
    suspend fun updateConfig(id: Long, name: String, type: String, link: String, outboundJson: String)

    @Delete
    suspend fun delete(server: ServerEntity)

    @Delete
    suspend fun deleteMany(servers: List<ServerEntity>)

    @Query("DELETE FROM servers")
    suspend fun deleteAll()

    @Query("UPDATE servers SET selected = 0")
    suspend fun clearSelection()

    @Query("UPDATE servers SET selected = 1 WHERE id = :id")
    suspend fun markSelected(id: Long)

    @Transaction
    suspend fun selectExclusive(id: Long) {
        clearSelection()
        markSelected(id)
    }
}
