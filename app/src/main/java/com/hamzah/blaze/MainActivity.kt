package com.hamzah.blaze

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.hamzah.blaze.data.Downloads
import com.hamzah.blaze.ui.BlazeRoot
import com.hamzah.blaze.ui.theme.BlazeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Downloads.init(this)
        setContent {
            BlazeTheme {
                BlazeRoot()
            }
        }
    }

}
