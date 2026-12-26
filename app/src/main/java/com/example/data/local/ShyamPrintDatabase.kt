package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.model.AuditEventEntity
import com.example.data.model.PrintOrderEntity
import com.example.data.model.ShopEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ShopDao {
    @Query("SELECT * FROM shops ORDER BY createdAt ASC")
    fun observeShops(): Flow<List<ShopEntity>>

    @Query("SELECT * FROM shops WHERE shopId = :shopId LIMIT 1")
    suspend fun getShopById(shopId: String): ShopEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertShop(shop: ShopEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertShops(shops: List<ShopEntity>)

    @Query("SELECT COUNT(*) FROM shops")
    suspend fun countShops(): Int
}

@Dao
interface PrintOrderDao {
    @Query("SELECT * FROM orders ORDER BY createdAt DESC")
    fun observeAllOrders(): Flow<List<PrintOrderEntity>>

    @Query("SELECT * FROM orders WHERE orderId = :orderId LIMIT 1")
    fun observeOrderById(orderId: String): Flow<PrintOrderEntity?>

    @Query("SELECT * FROM orders WHERE orderId = :orderId LIMIT 1")
    suspend fun getOrderById(orderId: String): PrintOrderEntity?

    @Query("SELECT * FROM orders WHERE status = 'PENDING_APPROVAL' ORDER BY createdAt DESC")
    fun observePendingOrders(): Flow<List<PrintOrderEntity>>

    @Query("SELECT COUNT(*) FROM orders WHERE status = 'PENDING_APPROVAL'")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM orders WHERE status = 'PENDING_APPROVAL'")
    suspend fun getPendingCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOrder(order: PrintOrderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOrders(orders: List<PrintOrderEntity>)

    @Query("DELETE FROM orders WHERE orderId = :orderId")
    suspend fun deleteOrderById(orderId: String)
}

@Dao
interface AuditEventDao {
    @Query("SELECT * FROM audit_events WHERE orderId = :orderId ORDER BY timestamp DESC")
    fun observeEventsForOrder(orderId: String): Flow<List<AuditEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvent(event: AuditEventEntity)
}

@Database(
    entities = [
        ShopEntity::class,
        PrintOrderEntity::class,
        AuditEventEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class ShyamPrintDatabase : RoomDatabase() {
    abstract fun shopDao(): ShopDao
    abstract fun printOrderDao(): PrintOrderDao
    abstract fun auditEventDao(): AuditEventDao

    companion object {
        @Volatile
        private var INSTANCE: ShyamPrintDatabase? = null

        fun getInstance(context: Context): ShyamPrintDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ShyamPrintDatabase::class.java,
                    "shyamprint_vault.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
