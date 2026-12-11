package com.aldorironfoot.paintaccesoriesinventory.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ItemEntity::class, WishlistEntity::class, WishlistItemEntity::class],
    version = 3,
    exportSchema = true
)
@TypeConverters(WishlistConverters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun itemDao(): ItemDao

    abstract fun wishlistDao(): WishlistDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /** v1 -> v2: "color" was renamed to "description" (same column, no data loss). */
        private val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE items RENAME COLUMN color TO description")
            }
        }

        /**
         * v2 -> v3: adds the wish list tables. Nothing in "items" is touched.
         *
         * The statements below have to match what Room generates for these entities exactly,
         * down to NOT NULL and the index name, or Room's own validation will refuse to open an
         * upgraded database. They were checked against the exported schema in app/schemas.
         */
        private val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `wishlists` (" +
                        "`wishlistId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `wishlist_items` (" +
                        "`wishlistItemId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`wishlistId` INTEGER NOT NULL, " +
                        "`barcode` TEXT, " +
                        "`brand` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`description` TEXT NOT NULL, " +
                        "`source` TEXT NOT NULL, " +
                        "FOREIGN KEY(`wishlistId`) REFERENCES `wishlists`(`wishlistId`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_wishlist_items_wishlistId` " +
                        "ON `wishlist_items` (`wishlistId`)"
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "paint_inventory.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
