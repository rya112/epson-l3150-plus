package io.github.rya112.l3150plus

import android.app.Application
import io.github.rya112.l3150plus.printer.PrintEngine

class PlusApp : Application() {
    val preferences by lazy { Preferences(this) }
    val engine by lazy { PrintEngine(this) }
}
