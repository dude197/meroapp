package app.mero

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import app.mero.ui.MeroApp
import app.mero.ui.theme.MeroTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MeroTheme {
                MeroApp()
            }
        }
    }
}
