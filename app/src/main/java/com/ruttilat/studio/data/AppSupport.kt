package com.ruttilat.studio.data

import com.ruttilat.studio.BuildConfig
import com.ruttilat.studio.R

object AppSupport {
    val DEVELOPER: String get() = say(R.string.ahmed_hayani)
    const val GITHUB = "https://github.com/voraCore/Ruttilat"
    const val WEBSITE = "https://ruttilat.pages.dev/"
    /** The website in the language of the interface. Arabic stands at its root. */
    val HOME: String get() = WEBSITE + InterfaceText.language.takeIf { it != AppLanguage.ARABIC }?.tag.orEmpty()
    val BINANCE_ID = BuildConfig.SUPPORT_BINANCE_ID
    val REDOTPAY_ID = BuildConfig.SUPPORT_REDOTPAY_ID
    const val BUY_ME_A_COFFEE = "https://buymeacoffee.com/ahmed03"
    val PAYMENT_EMAIL = BuildConfig.SUPPORT_PAYMENT_EMAIL
    const val DISCORD = "https://discord.gg/GSNmujU2Aj"
    const val INSTAGRAM = "https://www.instagram.com/hayani.ahmedo"
}
