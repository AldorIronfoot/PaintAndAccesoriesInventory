package com.aldorironfoot.paintaccesoriesinventory.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ItemDao {

    /** Read: live list of every item, used to back the inventory table. */
    @Query("SELECT * FROM items ORDER BY name ASC")
    fun getAll(): Flow<List<ItemEntity>>

    /** One-shot equivalent of [getAll], used for CSV export (no need to hold a Flow open for that). */
    @Query("SELECT * FROM items ORDER BY name ASC")
    suspend fun getAllOnce(): List<ItemEntity>

    @Query("SELECT * FROM items WHERE internalId = :internalId")
    suspend fun getById(internalId: Long): ItemEntity?

    /** Used by the "Do I already have the paint?" scan flow to look up a scanned barcode. */
    @Query("SELECT * FROM items WHERE barcode = :barcode LIMIT 1")
    suspend fun getByBarcode(barcode: String): ItemEntity?

    /** Insert: adds a new item, returns the generated internalId. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(item: ItemEntity): Long

    /** Update: persists edits (e.g. name, color or quantity) to an existing item. */
    @Update
    suspend fun update(item: ItemEntity)
}
