package io.github.yulbax.erkin.data.profile

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import io.github.yulbax.erkin.data.AppRouteEntity
import io.github.yulbax.erkin.data.ConnectionType
import kotlinx.coroutines.flow.Flow

const val SETTLE_MAINS_SQL =
    "UPDATE profiles SET mainServerId = " +
        "(SELECT IFNULL(g.currentId, s.id) FROM servers s LEFT JOIN server_groups g ON g.id = s.groupId ORDER BY s.hidden, s.position, s.id LIMIT 1) " +
        "WHERE mainServerId IS NULL AND mainGroupId IS NULL"

@Dao
interface ProfileDao {

    @Transaction
    @Query("SELECT * FROM profiles ORDER BY position, id")
    fun observeAll(): Flow<List<StoredProfile>>

    @Transaction
    @Query("SELECT * FROM profiles ORDER BY position, id")
    suspend fun getAll(): List<StoredProfile>

    @Transaction
    @Query("SELECT * FROM profiles WHERE active = 1")
    fun observeActive(): Flow<StoredProfile?>

    @Transaction
    @Query("SELECT * FROM profiles WHERE active = 1")
    suspend fun getActive(): StoredProfile?

    @Query("SELECT * FROM profiles ORDER BY position, id")
    suspend fun rows(): List<ProfileEntity>

    @Query("SELECT * FROM profiles WHERE id = :profileId")
    suspend fun row(profileId: Long): ProfileEntity?

    @Query("SELECT COALESCE(MAX(position), 0) FROM profiles")
    suspend fun lastPosition(): Int

    @Insert
    suspend fun insert(profile: ProfileEntity): Long

    @Update
    suspend fun update(profile: ProfileEntity)

    @Query("UPDATE profiles SET name = :name WHERE id = :profileId")
    suspend fun rename(profileId: Long, name: String)

    @Query("DELETE FROM profiles WHERE id = :profileId AND active = 0")
    suspend fun deleteInactive(profileId: Long): Int

    @Query("UPDATE profiles SET active = (id = :profileId) WHERE EXISTS (SELECT 1 FROM profiles WHERE id = :profileId)")
    suspend fun activate(profileId: Long)

    @Query("UPDATE profiles SET newAppsConnectionType = :channel WHERE newAppsConnectionType = ''")
    suspend fun fillNewApps(channel: String)

    @Query(
        "UPDATE profiles SET mainServerId = (SELECT id FROM servers WHERE id = :serverId), " +
            "mainGroupId = (SELECT id FROM server_groups WHERE id = :groupId) WHERE id = :profileId"
    )
    suspend fun setMain(profileId: Long, serverId: Long?, groupId: Long?)

    @Query(
        "UPDATE profiles SET mainGroupId = NULL, mainServerId = " +
            "(SELECT s.id FROM servers s JOIN server_groups g ON g.currentId = s.id WHERE g.id = profiles.mainGroupId) " +
            "WHERE mainGroupId IS NOT NULL AND mainGroupId NOT IN (SELECT groupId FROM servers WHERE groupId IS NOT NULL)"
    )
    suspend fun leaveEmptiedGroups()

    @Query(SETTLE_MAINS_SQL)
    suspend fun settleMains()

    @Upsert
    suspend fun upsertRoutes(routes: List<AppRouteEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRoutes(routes: List<AppRouteEntity>)

    @Query("DELETE FROM app_routes WHERE profileId = :profileId AND packageName IN (:packageNames)")
    suspend fun deleteRoutes(profileId: Long, packageNames: List<String>)

    @Query("UPDATE app_routes SET connectionType = :to, serverId = NULL WHERE profileId = :profileId AND connectionType = :from")
    suspend fun reassign(profileId: Long, from: ConnectionType, to: ConnectionType)

    @Query("UPDATE app_routes SET serverId = NULL WHERE profileId = :profileId AND serverId IN (:serverIds)")
    suspend fun unbindRoutes(profileId: Long, serverIds: List<Long>)

    @Query("UPDATE routing_rules SET serverId = NULL WHERE profileId = :profileId AND serverId IN (:serverIds)")
    suspend fun unbindRules(profileId: Long, serverIds: List<Long>)

    @Query(
        "INSERT INTO app_routes (profileId, packageName, connectionType, serverId) " +
            "SELECT :profileId, packageName, connectionType, serverId FROM app_routes WHERE profileId = :source"
    )
    suspend fun copyRoutes(source: Long, profileId: Long)

    @Query(
        "INSERT INTO routing_rules (profileId, type, value, target, position, serverId, app) " +
            "SELECT :profileId, type, value, target, position, serverId, app FROM routing_rules WHERE profileId = :source"
    )
    suspend fun copyRules(source: Long, profileId: Long)
}
