package com.hamzah.blaze

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.hamzah.blaze.data.Downloads
import com.hamzah.blaze.i18n.BlazeLanguage
import com.hamzah.blaze.i18n.BlazeLocale
import com.hamzah.blaze.ui.BlazeRoot
import com.hamzah.blaze.ui.theme.BlazeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        BlazeLanguage.init(this)
        Downloads.init(this)
        setContent {
            BlazeLocale {
                BlazeTheme {
                    BlazeRoot()
                }
            }
        }
    }

}
