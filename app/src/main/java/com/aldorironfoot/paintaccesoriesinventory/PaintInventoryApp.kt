package com.aldorironfoot.paintaccesoriesinventory

import android.app.Application
import com.aldorironfoot.paintaccesoriesinventory.data.AppDatabase
import com.aldorironfoot.paintaccesoriesinventory.data.CatalogLookup
import com.aldorironfoot.paintaccesoriesinventory.data.ItemRepository
import com.aldorironfoot.paintaccesoriesinventory.data.WishlistRepository

/**
 * Holds the app-wide singletons (DB + repository). There's no DI framework (Hilt/Koin) in
 * this project yet, so this is the manual equivalent -- if the project grows, this is the
 * natural place to swap in Hilt later.
 */
class PaintInventoryApp : Application() {
    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }
    val itemRepository: ItemRepository by lazy { ItemRepository(database.itemDao()) }
    val wishlistRepository: WishlistRepository by lazy { WishlistRepository(database.wishlistDao()) }

    override fun onCreate() {
        super.onCreate()
        // Loads StandardPaintCatalog.csv from assets into memory once, up front, so the first
        // barcode scan doesn't pay the (small) parse cost synchronously.
        CatalogLookup.init(this)
    }
}
