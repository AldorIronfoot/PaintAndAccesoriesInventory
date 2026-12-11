package com.aldorironfoot.paintaccesoriesinventory

import com.aldorironfoot.paintaccesoriesinventory.viewmodel.WISHLIST_ID_ARG

/**
 * Navigation routes, in one place so the pattern a destination is registered under and the
 * path a caller navigates to can't drift apart.
 */
object Routes {
    const val HOME = "home"
    const val CHECK_PAINT = "check_paint"
    const val INVENTORY = "inventory"
    const val ABOUT = "about"

    /** FAQ and suggestions, merged into one destination — see [screens.HelpScreen]. */
    const val HELP = "help"
    const val DONATIONS = "donations"
    const val WISHLISTS = "wishlists"

    /** Registered pattern for a single wish list; navigate with [wishlist]. */
    const val WISHLIST_PATTERN = "wishlists/{$WISHLIST_ID_ARG}"
    const val WISHLIST_ADD_PATTERN = "wishlists/{$WISHLIST_ID_ARG}/add"

    fun wishlist(wishlistId: Long): String = "wishlists/$wishlistId"

    fun wishlistAdd(wishlistId: Long): String = "wishlists/$wishlistId/add"
}
