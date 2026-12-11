package com.aldorironfoot.paintaccesoriesinventory.ui.theme

import androidx.compose.ui.graphics.Color

// A cool, dark palette: steel blue on blue-black. The blues are taken from the teal side
// of the launcher artwork (sampled #204757, brightest fleck #396474) and pushed toward
// blue; the artwork's gold is deliberately left out of the UI. Every tone below was
// checked against the surface it sits on — text pairs clear 4.5:1, outlines clear 3:1.

// Steel blue — primary.
val SteelBright = Color(0xFF7EB8DC)  // brightened from the sampled teal
val SteelDeep = Color(0xFF1C5A78)    // light theme's primary; carries white text
val SteelContainer = Color(0xFF245A73)
val SteelPale = Color(0xFFC8E7F5)
val SteelInk = Color(0xFF06222F)
val SteelInkDeep = Color(0xFF001E2C)

// Slate — secondary. Less saturated than the primary, so the two don't compete.
val SlateBright = Color(0xFF8FAFC4)
val SlateDeep = Color(0xFF3E5A6B)
val SlateContainer = Color(0xFF33505F)
val SlatePale = Color(0xFFD0E2ED)
val SlateInk = Color(0xFF12232E)
val SlateInkDeep = Color(0xFF0D202B)

// Cyan-teal — tertiary. The artwork's teal taken almost literally: cyan rather than
// green, so a third accent stays distinct from the primary without turning mint.
val AquaBright = Color(0xFF86CBD2)
val AquaDeep = Color(0xFF1C5C66)
val AquaContainer = Color(0xFF29585F)
val AquaPale = Color(0xFFB3E5EC)
val AquaInk = Color(0xFF00323A)
val AquaInkDeep = Color(0xFF001F24)

// Blue-black — the dark theme's surfaces, from deepest to lifted.
val Nearly = Color(0xFF0B0E13)
val NearlyLowest = Color(0xFF06080B)
val NearlyDim = Color(0xFF080A0E)
val NearlyLow = Color(0xFF101419)
val NearlyContainer = Color(0xFF141920)
val NearlyHigh = Color(0xFF1A2027)
val NearlyHighest = Color(0xFF202730)
val NearlyVariant = Color(0xFF2A323B)

// Cool off-white — the light theme's surfaces, and dark-theme text.
val Mist = Color(0xFFF5F8FA)
val MistBright = Color(0xFFFFFFFF)
val MistLow = Color(0xFFEFF4F7)
val MistContainer = Color(0xFFE9EFF3)
val MistHigh = Color(0xFFE3EAEF)
val MistHighest = Color(0xFFDDE5EB)
val MistDim = Color(0xFFDDE3E8)
val MistVariant = Color(0xFFDCE4EA)

// Text and outlines.
val TextOnDark = Color(0xFFDCE4EA)
val TextOnDarkMuted = Color(0xFFAFBCC7)
val TextOnLight = Color(0xFF141A1F)
val TextOnLightMuted = Color(0xFF414A52)
val OutlineDark = Color(0xFF7E8B96)
val OutlineVariantDark = Color(0xFF3A424B)
val OutlineLight = Color(0xFF6F7B85)
val OutlineVariantLight = Color(0xFFC0CAD2)
val InverseSurfaceDark = Color(0xFF15191E)
val InverseSurfaceLight = Color(0xFF29313A)

// Material 3 baseline error tones, kept as-is: a warning should not be brand-coloured.
val ErrorDark = Color(0xFFFFB4AB)
val OnErrorDark = Color(0xFF690005)
val ErrorContainerDark = Color(0xFF93000A)
val OnErrorContainerDark = Color(0xFFFFDAD6)
val ErrorLight = Color(0xFFBA1A1A)
val ErrorContainerLight = Color(0xFFFFDAD6)
val OnErrorContainerLight = Color(0xFF410002)
