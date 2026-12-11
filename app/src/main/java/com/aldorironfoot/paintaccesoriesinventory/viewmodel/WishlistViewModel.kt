package com.aldorironfoot.paintaccesoriesinventory.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aldorironfoot.paintaccesoriesinventory.PaintInventoryApp
import com.aldorironfoot.paintaccesoriesinventory.data.WishlistSummary
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One-shot outcome of creating a wish list, so the screen can jump straight into it. */
sealed class WishlistEvent {
    data class Created(val wishlistId: Long, val name: String) : WishlistEvent()
    data object NameRequired : WishlistEvent()
}

class WishlistViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = (application as PaintInventoryApp).wishlistRepository

    val wishlists: StateFlow<List<WishlistSummary>> = repository.getSummaries().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    private val _events = MutableSharedFlow<WishlistEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<WishlistEvent> = _events

    fun createWishlist(name: String) {
        viewModelScope.launch {
            val id = repository.createWishlist(name, System.currentTimeMillis())
            _events.tryEmit(
                if (id == null) WishlistEvent.NameRequired
                else WishlistEvent.Created(id, name.trim())
            )
        }
    }

    fun renameWishlist(wishlistId: Long, name: String) {
        viewModelScope.launch { repository.renameWishlist(wishlistId, name) }
    }

    fun deleteWishlist(wishlistId: Long) {
        viewModelScope.launch { repository.deleteWishlist(wishlistId) }
    }
}
