package com.velocity.agent.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "opportunities")
data class OpportunityEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entityName: String,
    val summary: String,
    val channel: String,
    val url: String,
    val detectedAtMillis: Long = System.currentTimeMillis(),
    val status: String = "READY_FOR_APPROVAL", // READY_FOR_APPROVAL, OWNER_ACTION_NEEDED, SUBMITTED_UNVERIFIED, VERIFIED, BLOCKED
    val blockReason: String? = null,
    val attachedFile: String = "General_Best.pdf",
    val currentSalary: Int = 11500,
    val expectedSalary: Int = 12000,
    val proposedAnswersJson: String = "{}",
    val proofPage: Boolean = false,
    val proofPortalList: Boolean = false,
    val proofEmail: Boolean = false
)

@Entity(tableName = "blacklist")
data class BlacklistEntity(
    @PrimaryKey val normalizedName: String,
    val displayName: String,
    val reason: String = "Hard excluded"
)

@Entity(tableName = "registry")
data class RegistryEntity(
    @PrimaryKey val normalizedEntity: String,
    val displayName: String,
    val channel: String,
    val status: String,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Dao
interface VelocityDao {
    @Query("SELECT * FROM opportunities ORDER BY detectedAtMillis DESC")
    fun observeOpportunities(): Flow<List<OpportunityEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOpportunity(item: OpportunityEntity): Long

    @Update
    suspend fun updateOpportunity(item: OpportunityEntity)

    @Query("SELECT * FROM blacklist ORDER BY displayName ASC")
    fun observeBlacklist(): Flow<List<BlacklistEntity>>

    @Query("SELECT normalizedName FROM blacklist")
    suspend fun getAllBlacklistedNames(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBlacklist(item: BlacklistEntity)

    @Query("SELECT * FROM registry ORDER BY updatedAtMillis DESC")
    fun observeRegistry(): Flow<List<RegistryEntity>>

    @Query("SELECT normalizedEntity FROM registry")
    suspend fun getAllRegistryNames(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRegistry(item: RegistryEntity)
}

@Database(
    entities = [OpportunityEntity::class, BlacklistEntity::class, RegistryEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun velocityDao(): VelocityDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "velocity_agent.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
