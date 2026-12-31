package com.ruttilat.studio.update

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** This build is updated by the store that delivers it. It asks no site, declares no permission and installs nothing. */
object Updates {
    const val PRESENT = false
    fun attach(application: Application) = Unit
    fun guard(busy: (() -> Boolean)?) = Unit
}

@Composable
fun UpdateNotice(modifier: Modifier = Modifier) = Unit

@Composable
fun UpdateEntry() = Unit
