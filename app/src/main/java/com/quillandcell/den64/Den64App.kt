package com.quillandcell.den64

import android.app.Application
import com.quillandcell.den64.data.AppDatabase

class Den64App : Application() {
    /** Single Room instance per process (the :emu process gets its own, kept in sync). */
    val database: AppDatabase by lazy { AppDatabase.build(this) }
}
