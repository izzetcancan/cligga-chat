package com.cligga.cliggachat.ui.util

import android.content.Context
import android.content.ContextWrapper
import androidx.fragment.app.FragmentActivity


tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}