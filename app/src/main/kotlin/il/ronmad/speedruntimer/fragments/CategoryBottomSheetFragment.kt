package il.ronmad.speedruntimer.fragments

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import il.ronmad.speedruntimer.databinding.CategoryBottomSheetDialogBinding

/**
 * The actions offered on a category. The sheet is a dialog fragment, so the framework recreates it
 * after a configuration change and any listener held as a field on it would be lost. The chosen
 * action is therefore reported back through [setFragmentResultListener], which reaches whoever is
 * listening however the sheet came to be on screen.
 */
class CategoryBottomSheetFragment : BottomSheetDialogFragment() {

    private var _viewBinding: CategoryBottomSheetDialogBinding? = null
    private val viewBinding get() = _viewBinding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _viewBinding = CategoryBottomSheetDialogBinding.inflate(inflater, container, false)
        return viewBinding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewBinding.launchTimerItem.setOnClickListener {
            reportAction(ACTION_LAUNCH_TIMER)
            dismissAllowingStateLoss()
        }
        viewBinding.viewSplitsItem.setOnClickListener {
            reportAction(ACTION_VIEW_SPLITS)
            dismissAllowingStateLoss()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _viewBinding = null
    }

    private fun reportAction(action: String) {
        parentFragmentManager.setFragmentResult(
            REQUEST_KEY, Bundle().apply { putString(KEY_ACTION, action) }
        )
    }

    companion object {

        const val REQUEST_KEY = "category_bottom_sheet"
        const val KEY_ACTION = "action"
        const val ACTION_LAUNCH_TIMER = "launch_timer"
        const val ACTION_VIEW_SPLITS = "view_splits"
    }
}