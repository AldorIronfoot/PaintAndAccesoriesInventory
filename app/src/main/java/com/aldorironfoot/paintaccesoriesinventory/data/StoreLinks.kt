package com.aldorironfoot.paintaccesoriesinventory.data

import android.net.Uri

/**
 * Builds "where can I buy this" links for wish list paints.
 *
 * The store domain and the affiliate tag both come from string resources, per locale, because
 * affiliate programmes issue a separate tag per marketplace — an amazon.es tag earns nothing
 * on amazon.com. See store_search_domain / store_affiliate_tag in strings.xml.
 *
 * With no tag configured the link is a plain product search: it works, it just earns nothing.
 * That is the deliberate default, so the feature ships useful and becomes revenue by filling
 * in one string per locale once a programme has approved the app. Two things to settle before
 * doing that: most affiliate programmes require approval for use inside a mobile app rather
 * than a website, and a link that earns commission has to be disclosed to the user — which is
 * what [isAffiliate] drives on the wish list screen.
 */
object StoreLinks {

    /** True when a tag is configured, i.e. when links earn commission and need disclosing. */
    fun isAffiliate(affiliateTag: String): Boolean = affiliateTag.isNotBlank()

    /**
     * A search URL for [brand] + [name] at [domain], tagged if [affiliateTag] is set.
     *
     * Built through [Uri.Builder] rather than string concatenation so paint names with spaces,
     * ampersands or accents are encoded properly — "Vallejo Blanco & Hueso" would otherwise
     * produce a broken query.
     */
    fun searchUrl(domain: String, affiliateTag: String, brand: String, name: String): String {
        val builder = Uri.Builder()
            .scheme("https")
            .authority(domain.trim().removePrefix("https://").removePrefix("http://").trimEnd('/'))
            .appendPath("s")
            .appendQueryParameter("k", searchTerms(brand, name))
        if (isAffiliate(affiliateTag)) {
            builder.appendQueryParameter("tag", affiliateTag.trim())
        }
        return builder.build().toString()
    }

    /**
     * Catalogue names often already carry the brand ("AK11002 OFFWHITE" under brand "AK"), so
     * the brand is only prepended when the name doesn't already start with it. Otherwise the
     * query reads "AK AK11002 OFFWHITE" and the store's own search does worse with it.
     */
    private fun searchTerms(brand: String, name: String): String {
        val cleanBrand = brand.trim()
        val cleanName = name.trim()
        return when {
            cleanBrand.isEmpty() -> cleanName
            cleanName.startsWith(cleanBrand, ignoreCase = true) -> cleanName
            else -> "$cleanBrand $cleanName"
        }
    }
}
