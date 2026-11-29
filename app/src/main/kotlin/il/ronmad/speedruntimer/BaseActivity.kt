package il.ronmad.speedruntimer

import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding

/**
 * Draws the whole window behind the system bars and pads the content view by the resulting
 * insets. Android 15+ enforces edge-to-edge for apps targeting it, so every screen goes
 * through here instead of relying on `fitsSystemWindows`.
 */
abstract class BaseActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
    }

    protected fun applyContentInsets(view: View) {
        ViewCompat.setOnApplyWindowInsetsListener(view) { target, insets ->
            val systemBars = systemBarInsets(insets)
            target.updatePadding(
                left = systemBars.left,
                top = systemBars.top,
                right = systemBars.right,
                bottom = systemBars.bottom
            )
            insets
        }
    }

    /**
     * Pads the top of a screen's app bar by the status bar inset, so the bar's own colour runs
     * behind the system clock instead of leaving a bare strip of window background above it -
     * which is what left the clock drawn in white on white.
     */
    protected fun applyTopInsets(view: View) {
        ViewCompat.setOnApplyWindowInsetsListener(view) { target, insets ->
            target.updatePadding(top = systemBarInsets(insets).top)
            insets
        }
    }

    protected fun systemBarInsets(insets: WindowInsetsCompat) = insets.getInsets(
        WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
    )
}