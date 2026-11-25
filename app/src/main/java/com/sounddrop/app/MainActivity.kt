package com.sounddrop.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.LocalContext
import com.sounddrop.app.ui.AppRoot
import com.sounddrop.app.ui.theme.SoundDropTheme

class MainActivity : ComponentActivity() {

    private val shareTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        consumeShare(intent)

        setContent {
            SoundDropTheme {
                val context = LocalContext.current
                val permission = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { }

                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                AppRoot(app = application as SoundDropApp, shareTick = shareTick.intValue)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeShare(intent)
    }

    /** Every share that lands here starts one import per link and jumps to the library. */
    private fun consumeShare(intent: Intent?) {
        if (intent == null) return
        val app = application as SoundDropApp
        val texts = mutableListOf<String>()

        when (intent.action) {
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("text/") != true &&
                    intent.type?.startsWith("video/") != true
                ) return
                intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let(texts::add)
                intent.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { it.isNotBlank() }?.let(texts::add)
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                intent.getStringArrayListExtra(Intent.EXTRA_TEXT)?.forEach { value ->
                    if (!value.isNullOrBlank()) texts += value
                }
                intent.clipData?.let { clip ->
                    for (index in 0 until clip.itemCount) {
                        val text = clip.getItemAt(index).coerceToText(this)?.toString()
                        if (!text.isNullOrBlank()) texts += text
                    }
                }
            }

            else -> return
        }

        // Some apps only put the link in the clip data for a single share too.
        if (texts.isEmpty()) {
            intent.clipData?.let { clip ->
                for (index in 0 until clip.itemCount) {
                    val text = clip.getItemAt(index).coerceToText(this)?.toString()
                    if (!text.isNullOrBlank()) texts += text
                }
            }
        }

        if (texts.isEmpty()) return

        texts.distinct().forEach { app.imports.submit(it) }
        shareTick.intValue++
        // Stop the same intent being replayed on a configuration change.
        intent.action = null
    }
}
