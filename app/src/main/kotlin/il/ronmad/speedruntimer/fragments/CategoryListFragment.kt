package il.ronmad.speedruntimer.fragments

import android.content.Intent
import androidx.core.net.toUri
import android.os.Bundle
import android.provider.Settings
import android.view.ActionMode
import android.view.View
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.fragment.app.setFragmentResultListener
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.snackbar.Snackbar
import il.ronmad.speedruntimer.ARG_GAME_NAME
import il.ronmad.speedruntimer.Dialogs
import il.ronmad.speedruntimer.R
import il.ronmad.speedruntimer.TimerService
import il.ronmad.speedruntimer.TAG_CATEGORY_BOTTOM_SHEET_DIALOG
import il.ronmad.speedruntimer.TAG_SPLITS_LIST_FRAGMENT
import il.ronmad.speedruntimer.adapters.CategoryAdapter
import il.ronmad.speedruntimer.data.Category
import il.ronmad.speedruntimer.data.Game
import il.ronmad.speedruntimer.databinding.FragmentCategoryListBinding
import il.ronmad.speedruntimer.showToast
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class CategoryListFragment : BaseFragment<FragmentCategoryListBinding>(FragmentCategoryListBinding::inflate) {

    private lateinit var gameName: String
    private var game: Game? = null
    private var categories: List<Category> = emptyList()
    private var selectedCategory: Category? = null
    private var mAdapter: CategoryAdapter? = null
    var mActionMode: ActionMode? = null
    private var mActionModeCallback: MyActionModeCallback? = null
    private lateinit var getOverlayPermissionAndLaunchTimer: ActivityResultLauncher<Intent>

    /**
     * Whether we're mid-request for the overlay permission for *this* category screen. Kept
     * per-instance and in saved state, so a flag set on one game can't auto-launch a timer on
     * another game's category screen.
     */
    private var waitingForTimerPermission = false
    private var permissionRetryJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        gameName = requireArguments().getString(ARG_GAME_NAME)!!

        mActionBar?.apply {
            title = gameName
            setDisplayHomeAsUpEnabled(true)
        }

        // The sheet is recreated on a configuration change, so it reports its choice here instead
        // of through a listener that would not survive.
        setFragmentResultListener(CategoryBottomSheetFragment.REQUEST_KEY) { _, result ->
            when (result.getString(CategoryBottomSheetFragment.KEY_ACTION)) {
                CategoryBottomSheetFragment.ACTION_VIEW_SPLITS -> viewSplits()
                CategoryBottomSheetFragment.ACTION_LAUNCH_TIMER -> checkPermissionAndStartTimer()
            }
        }

        getOverlayPermissionAndLaunchTimer =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                if (Settings.canDrawOverlays(context)) {
                    launchTimer()
                } else {
                    // The permission was denied or the settings screen was dismissed: give up so a
                    // later resume doesn't quietly retry or fire a timer nobody asked for.
                    waitingForTimerPermission = false
                }
            }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // A pending timer launch survives a rotation, so restoring the flag here keeps the retry
        // behaviour that was there before the view was torn down.
        savedInstanceState?.getLong(STATE_SELECTED_CATEGORY_ID, NO_ID)?.let { id ->
            if (id != NO_ID) {
                launchOnView {
                    selectedCategory = repository.getCategoryById(id)
                }
            }
        }
        waitingForTimerPermission =
            savedInstanceState?.getBoolean(STATE_WAITING_FOR_PERMISSION) ?: false
        setupRecyclerView()
        setupActionMode()
        refreshList()

        fabAdd.setOnClickListener { onFabAddPressed() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        selectedCategory?.let { outState.putLong(STATE_SELECTED_CATEGORY_ID, it.id) }
        outState.putBoolean(STATE_WAITING_FOR_PERMISSION, waitingForTimerPermission)
    }

    override fun onDestroyView() {
        permissionRetryJob?.cancel()
        permissionRetryJob = null
        super.onDestroyView()
    }

    override fun onResume() {
        super.onResume()
        refreshList()
        if (waitingForTimerPermission) {
            if (!TimerService.IS_ACTIVE) {
                if (Settings.canDrawOverlays(context)) {
                    launchTimer()
                } else {
                    checkPermissionAndStartTimerDelayed()
                }
            }
        }
    }

    private fun launchTimer() {
        waitingForTimerPermission = false
        val category = selectedCategory ?: return
        TimerService.launchTimer(context, gameName, category.name)
    }

/**
     * Reloads the game's categories. [clearSelection] ends the contextual selection, which is
     * what a change to the categories themselves calls for; a plain resume — coming back from
     * another app, say — leaves a selection the user was in the middle of alone.
     */
    internal fun refreshList(clearSelection: Boolean = false) {
        launchIfViewAlive { binding ->
            game = repository.getGameByName(gameName)
            categories = repository.getCategories(game?.id ?: 0L)
            mAdapter?.data = categories
            binding?.emptyList?.visibility = if (categories.isEmpty()) View.VISIBLE else View.GONE
            if (clearSelection) mActionMode?.finish()
        }
    }

    private fun setupActionMode() {
        mActionModeCallback = MyActionModeCallback(mAdapter!!).apply {
            onEditPressed = {
                mAdapter?.selectedItems?.singleOrNull()?.let { id ->
                    categories.firstOrNull { it.id == id }?.let {
                        Dialogs.showEditCategoryDialog(activity, it, categories.map { c -> c.name }) { name, pbTime, runCount ->
                            actionEditCategory(it, name, pbTime, runCount)
                        }
                    }
                }
            }
            onDeletePressed = {
                mAdapter?.let {
                    actionRemoveCategories(it.selectedItems)
                }
            }
            onDestroy = { mActionMode = null }
        }
    }

    private fun setupRecyclerView() {
        mAdapter = CategoryAdapter(activity, categories).apply {
            onItemClickListener = { holder, position ->
                if (mActionMode == null) {
                    selectedCategory = holder.item
                    showBottomSheetDialog()
                } else {
                    mAdapter?.toggleItemSelected(position)
                    mActionMode?.invalidate()
                }
            }
            onItemLongClickListener = { _, position ->
                if (mActionMode == null) {
                    mAdapter?.toggleItemSelected(position)
                    mActionMode = activity.startActionMode(mActionModeCallback)
                    true
                } else false
            }
        }
        viewBinding.recyclerView.apply {
            layoutManager = LinearLayoutManager(activity)
            adapter = mAdapter
            addItemDecoration(DividerItemDecoration(activity, DividerItemDecoration.VERTICAL))
            ViewCompat.setNestedScrollingEnabled(this, false)
        }
    }

    override fun onFabAddPressed() {
        val game = game ?: return
        Dialogs.showNewCategoryDialog(activity, game, categories.map { it.name }) {
            addCategory(it)
        }
    }

    private fun checkPermissionAndStartTimer() {
        context?.let {
            if (!Settings.canDrawOverlays(it)) {
                waitingForTimerPermission = true
                it.showToast(it.getString(R.string.toast_allow_permission), 1)
                getOverlayPermissionAndLaunchTimer.launch(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        "package:${activity.packageName}".toUri()
                    )
                )
            } else {
                launchTimer()
            }
        }
    }

    /**
     * The overlay permission can take a moment to register after the user grants it, so the check
     * is retried a few times. Runs as a cancellable coroutine tied to this fragment, so the
     * retries stop as soon as it goes away instead of piling up across resumes.
     */
    private fun checkPermissionAndStartTimerDelayed() {
        permissionRetryJob?.cancel()
        permissionRetryJob = lifecycleScope.launch {
            repeat(3) {
                delay(500)
                if (!isActive) return@launch
                if (Settings.canDrawOverlays(context)) {
                    launchTimer()
                    return@launch
                }
            }
        }
    }

    private fun addCategory(name: String) {
        val game = game ?: return
        launchOnView {
            repository.addCategory(game, name)
            refreshList(clearSelection = true)
        }
    }

    private fun editCategory(category: Category, newName: String, newBestTime: Long, newRunCount: Int) {
        launchOnView {
            repository.updateCategory(category, newName, newBestTime, newRunCount)
            refreshList(clearSelection = true)
        }
    }

    private fun removeCategories(toRemove: Collection<Long>) {
        if (toRemove.isEmpty()) return
        launchOnView {
            repository.removeCategories(toRemove)
            refreshList(clearSelection = true)
        }
    }

    private fun viewSplits() {
        val category = selectedCategory ?: return
        activity.supportFragmentManager.beginTransaction()
            .setCustomAnimations(
                R.anim.fade_in, R.anim.fade_out,
                R.anim.fade_in, R.anim.fade_out
            )
            .replace(
                R.id.fragment_container,
                SplitsFragment.newInstance(gameName, category.name),
                TAG_SPLITS_LIST_FRAGMENT
            )
            .addToBackStack(null)
            .commit()
    }

    private fun showBottomSheetDialog() {
        CategoryBottomSheetFragment()
            .show(activity.supportFragmentManager, TAG_CATEGORY_BOTTOM_SHEET_DIALOG)
    }

    private fun actionRemoveCategories(toRemove: Collection<Long>) {
        if (toRemove.isEmpty()) return
        launchOnView {
            val selected = repository.getCategoriesByIds(toRemove)
            selected.singleOrNull()?.let {
                if (it.bestTime > 0) {
                    Dialogs.showDeleteCategoryDialog(activity, it) {
                        removeCategories(toRemove)
                    }
                } else {
                    removeCategories(toRemove)
                }
            } ?: Dialogs.showDeleteCategoriesDialog(activity) {
                removeCategories(toRemove)
            }
        }
    }

    private fun actionEditCategory(category: Category, newName: String, newBestTime: Long, newRunCount: Int) {
        val prevName = category.name
        val prevBestTime = category.bestTime
        val prevRunCount = category.runCount
        editCategory(category, newName, newBestTime, newRunCount)
        showEditedCategorySnackbar(category, prevName, prevBestTime, prevRunCount)
    }

    private fun showEditedCategorySnackbar(category: Category, prevName: String, prevBestTime: Long, prevRunCount: Int) {
        val message = getString(R.string.category_edited, gameName, prevName)
        val view = view ?: return
        Snackbar.make(view, message, Snackbar.LENGTH_LONG)
            .setAction(R.string.undo) {
                // The snackbar is anchored above the fragment's view, so it can outlive it; the
                // undo has to check the view is still there before reaching for it.
                if (view.isAttachedToWindow) {
                    editCategory(category, prevName, prevBestTime, prevRunCount)
                }
            }.show()
    }

    companion object {

        private const val STATE_SELECTED_CATEGORY_ID = "selected_category_id"
        private const val STATE_WAITING_FOR_PERMISSION = "waiting_for_timer_permission"
        private const val NO_ID = -1L

        fun newInstance(gameName: String) = CategoryListFragment().apply {
            arguments = Bundle().also { it.putString(ARG_GAME_NAME, gameName) }
        }
    }
}