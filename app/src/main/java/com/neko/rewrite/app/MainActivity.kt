package com.neko.rewrite.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import com.neko.rewrite.app.theme.NekoTheme
import com.neko.rewrite.app.ui.navigation.NekoNavHost

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            NekoTheme {
                NekoNavHost()
            }
        }
    }
}

@Composable
fun NekoRewriteApp() {
    NekoNavHost()
}
