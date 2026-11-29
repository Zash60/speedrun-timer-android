package il.ronmad.speedruntimer.fragments

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.ActionBar
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.viewbinding.ViewBinding
import com.google.android.material.floatingactionbutton.FloatingActionButton
import il.ronmad.speedruntimer.activities.MainActivity
import il.ronmad.speedruntimer.data.GameRepository
import il.ronmad.speedruntimer.padBottomForNavigationBar
import kotlinx.coroutines.launch

abstract class BaseFragment<T : ViewBinding>(private val bindingInflater: (LayoutInflater, ViewGroup?, Boolean) -> T) : Fragment() {

    private var _viewBinding: T? = null
    internal val viewBinding get() = _viewBinding!!
    private val viewBindingOrNull get() = _viewBinding

    protected val repository: GameRepository
        get() = GameRepository

    protected val activity: MainActivity
        get() = requireActivity() as MainActivity

    protected val mActionBar: ActionBar?
        get() = activity.supportActionBar

    protected val fabAdd: FloatingActionButton
        get() = activity.viewBinding.fabAdd

    /** Runs [block] tied to the view lifecycle, so it is cancelled when the view goes away. */
    protected fun launchOnView(block: suspend () -> Unit) {
        viewLifecycleOwner.lifecycleScope.launch { block() }
    }

    /**
     * Runs [block] tied to the fragment's lifecycle rather than its view's, for work that can be
     * triggered from outside the fragment while its view is destroyed on the back stack. The block
     * receives the current view binding, or null when there is none, so it can decide what to do.
     */
    protected fun launchIfViewAlive(block: suspend (binding: T?) -> Unit) {
        lifecycleScope.launch { block(viewBindingOrNull) }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _viewBinding = bindingInflater(inflater, container, false)
        return viewBinding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Every screen here is a scrolling list, and the window is drawn edge to edge, so the
        // last row would otherwise sit under the navigation bar.
        view.padBottomForNavigationBar()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _viewBinding = null
    }

    abstract fun onFabAddPressed()
}