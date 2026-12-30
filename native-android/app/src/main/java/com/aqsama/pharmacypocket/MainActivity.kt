package com.aqsama.pharmacypocket

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.aqsama.pharmacypocket.data.PharmacyRepository
import com.aqsama.pharmacypocket.ui.Incoming
import com.aqsama.pharmacypocket.ui.PharmacyApp

class MainActivity : ComponentActivity() {
    private val repository by lazy { PharmacyRepository(applicationContext) }
    private var incoming by mutableStateOf<Incoming?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A rotated screen keeps its intent; what it brought was already taken.
        if (savedInstanceState == null) incoming = Incoming.from(intent, this)
        setContent {
            PharmacyApp(repository, incoming) { incoming = null }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        Incoming.from(intent, this)?.let { incoming = it }
    }
}
