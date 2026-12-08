package com.gv.soquyetdinh

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.gv.soquyetdinh.ui.navigation.AppNavigation
import com.gv.soquyetdinh.ui.theme.SqdTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SqdTheme {
                AppNavigation()
            }
        }
    }
}