package com.gasp.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "materials")
data class MaterialEntity(@PrimaryKey val id: String, val label: String)

@Entity(tableName = "razors", indices = [Index("materialId")], foreignKeys = [ForeignKey(entity = MaterialEntity::class, parentColumns = ["id"], childColumns = ["materialId"])])
data class RazorEntity(
    @PrimaryKey val id: String,
    val name: String,
    val manufacturer: String?,
    val materialId: String?,
    val description: String?,
    val createdAt: String,
    val updatedAt: String,
    val revision: Int,
    val deletedAt: String? = null,
    val model: String? = null,
    val country: String? = null,
    val productionYear: String? = null,
    val currentRecord: String? = null,
    @ColumnInfo(defaultValue = "'in_collection'") val status: String = "in_collection",
    val spineMeasurement: String? = null,
    val bladeWidthRecord: String? = null,
    val acquiredOn: String? = null,
)

@Entity(tableName = "history", indices = [Index("razorId")], foreignKeys = [ForeignKey(entity = RazorEntity::class, parentColumns = ["id"], childColumns = ["razorId"])])
data class HistoryEntity(
    @PrimaryKey val id: String,
    val razorId: String,
    val event: String,
    val beforeSnapshot: String?,
    val afterSnapshot: String?,
    val createdAt: String,
)

@Dao
interface CatalogDao {
    @Query("SELECT * FROM materials ORDER BY label COLLATE NOCASE")
    fun observeMaterials(): Flow<List<MaterialEntity>>
    @Query("SELECT * FROM materials WHERE id = :id")
    suspend fun findMaterial(id: String): MaterialEntity?
    @Query("SELECT * FROM materials WHERE label = :label LIMIT 1")
    suspend fun findMaterialByLabel(label: String): MaterialEntity?
    @Insert suspend fun insertMaterial(material: MaterialEntity)
    @Query("SELECT * FROM razors WHERE deletedAt IS NULL ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<RazorEntity>>
    @Query("SELECT * FROM razors WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeDeleted(): Flow<List<RazorEntity>>
    @Query("SELECT * FROM razors WHERE id = :id")
    suspend fun find(id: String): RazorEntity?
    @Insert suspend fun insert(razor: RazorEntity)
    @Update suspend fun update(razor: RazorEntity)
    @Insert suspend fun insertHistory(entry: HistoryEntity)
    @Query("SELECT * FROM history WHERE razorId = :id ORDER BY createdAt, id")
    suspend fun history(id: String): List<HistoryEntity>
}

@Database(entities = [RazorEntity::class, HistoryEntity::class, MaterialEntity::class], version = 4)
@ConstructedBy(CatalogDatabaseConstructor::class)
abstract class CatalogDatabase : RoomDatabase() { abstract fun catalogDao(): CatalogDao }

@Suppress("NO_ACTUAL_FOR_EXPECT")
expect object CatalogDatabaseConstructor : RoomDatabaseConstructor<CatalogDatabase> { override fun initialize(): CatalogDatabase }
