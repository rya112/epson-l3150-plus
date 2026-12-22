package io.github.rya112.verso

import android.app.Application
import io.github.rya112.verso.printer.PrintEngine

class VersoApp : Application() {
    val preferences by lazy { Preferences(this) }
    val engine by lazy { PrintEngine(this) }
}
