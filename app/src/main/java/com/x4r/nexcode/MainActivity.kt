package com.x4r.nexcode

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.enableEdgeToEdge
import com.x4r.nexcode.ui.NexcodeApp
import com.x4r.nexcode.ui.state.NexcodeViewModel
import com.x4r.nexcode.ui.theme.NexcodeTheme

class MainActivity : ComponentActivity() {
    private val viewModel: NexcodeViewModel by viewModels {
        NexcodeViewModel.Factory(application)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // FLAG_SECURE (F-14): the app shows API keys (masked), chat prompts
        // and source code; without this the screen content appears in
        // screenshots, screen recordings and the recents thumbnail. This is
        // best-effort OS protection, not a guarantee: it cannot stop a
        // rooted device, ADB screen capture or a camera pointed at the
        // screen. It DOES get in the way of legitimate support screenshots,
        // so it can be switched off by setting ALLOW_SCREEN_CAPTURE = true
        // below (deliberate, documented, default OFF = secure).
        if (!ALLOW_SCREEN_CAPTURE) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        }
        enableEdgeToEdge()
        setContent {
            NexcodeTheme {
                NexcodeApp(viewModel = viewModel)
            }
        }
    }

    companion object {
        /**
         * Set to true only for a support/debugging build where screenshots
         * of the app are needed. Never true in a distributed build: with
         * FLAG_SECURE off, keys, chat and code leak into screenshots and the
         * recents screen.
         */
        private const val ALLOW_SCREEN_CAPTURE = false
    }
}
