package app.mero

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.fragment.app.FragmentActivity
import app.mero.ui.MeroApp
import app.mero.ui.theme.MeroTheme

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MeroTheme {
                MeroApp()
            }
        }
    }
}
