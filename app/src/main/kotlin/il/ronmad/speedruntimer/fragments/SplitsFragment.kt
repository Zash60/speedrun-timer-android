package il.ronmad.speedruntimer.fragments

import android.net.Uri
import android.os.Bundle
import android.view.*
import android.widget.AdapterView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.core.view.MenuProvider
import androidx.core.view.ViewCompat
import androidx.lifecycle.Lifecycle
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import il.ronmad.speedruntimer.*
import il.ronmad.speedruntimer.adapters.SplitAdapter
import il.ronmad.speedruntimer.data.Category
import il.ronmad.speedruntimer.data.Game
import il.ronmad.speedruntimer.data.Split
import il.ronmad.speedruntimer.data.sumOfBestSegments
import il.ronmad.speedruntimer.databinding.FragmentSplitsBinding
import il.ronmad.speedruntimer.lss.LiveSplitFile
import il.ronmad.speedruntimer.lss.LssRun
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

class SplitsFragment : BaseFragment<FragmentSplitsBinding>(FragmentSplitsBinding::inflate) {

    private lateinit var category: Category
    private lateinit var gameName: String
    private lateinit var categoryName: String
    private var game: Game? = null
    private var splits: List<Split> = emptyList()
    private var mAdapter: SplitAdapter? = null
    private var mActionMode: ActionMode? = null
    private var mActionModeCallback: MyActionModeCallback? = null

    /** Set while a split dialog is open, so the picked image can be handed back to it. */
    private var openImageController: SplitImageController? = null

    private val pickTimerBackground = registerForActivityResult(PickVisualMedia()) { uri ->
        uri?.let { onTimerBackgroundPicked(it) }
    }

    private val pickSplitImage = registerForActivityResult(PickVisualMedia()) { uri ->
        val controller = openImageController ?: return@registerForActivityResult
        if (uri == null) controller.onImagePickCancelled() else controller.onImagePicked(uri)
    }

    /** Set while the system asks where to write, so the run can be written once it answers. */
    private var pendingExport: LssRun? = null

    /**
     * Splits files have no MIME type of their own, and asking for one only makes the system
     * append an extension of its own to the name, so the file is written with the name as given.
     */
    private val exportLivesplitFile =
        registerForActivityResult(CreateDocument("*/*")) { uri ->
            val run = pendingExport
            pendingExport = null
            if (uri != null && run != null) writeLivesplit(uri, run)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        gameName = requireArguments().getString(ARG_GAME_NAME)!!
        categoryName = requireArguments().getString(ARG_CATEGORY_NAME)!!
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupMenu()
        setupRecyclerView()
        setupActionMode()
        setupComparisonSpinner()
        refresh()

        fabAdd.setOnClickListener { onFabAddPressed() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun setupMenu() {
        requireActivity().addMenuProvider(
            object : MenuProvider {
                override fun onCreateMenu(menu: Menu, inflater: MenuInflater) {
                    inflater.inflate(R.menu.splits_actions, menu)
                }

                override fun onPrepareMenu(menu: Menu) {
                    val hasBackground = game?.imagePath != null
                    menu.findItem(R.id.menu_remove_timer_background)?.isVisible = hasBackground
                }

                override fun onMenuItemSelected(item: MenuItem): Boolean = when (item.itemId) {
                    R.id.menu_clear_splits -> {
                        onClearSplitsPressed()
                        true
                    }
                    R.id.menu_export_livesplit -> {
                        onExportLivesplitPressed()
                        true
                    }
                    R.id.menu_set_timer_background -> {
                        pickTimerBackground.launch(
                            PickVisualMediaRequest(PickVisualMedia.ImageOnly)
                        )
                        true
                    }
                    R.id.menu_remove_timer_background -> {
                        onRemoveTimerBackgroundPressed()
                        true
                    }
                    else -> false
                }
            },
            viewLifecycleOwner,
            Lifecycle.State.RESUMED
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        openImageController = null
        mActionBar?.subtitle = null
    }

    override fun onFabAddPressed() {
        val controller = SplitImageController { launchSplitImagePicker() }
        openImageController = controller
        Dialogs.showNewSplitDialog(
            activity, splits.size, splits.map { it.name }, controller
        ) { name, position, image ->
            addSplit(name, position, image)
        }
    }

    private fun launchSplitImagePicker() {
        pickSplitImage.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
    }

    private fun onTimerBackgroundPicked(uri: Uri) {
        val game = game ?: return
        launchOnView {
            val stored = Images.store(
                requireContext(),
                uri,
                Images.gameFileName(game.id),
                Images.GAME_MAX_DIMENSION
            )
            if (stored == null) {
                requireContext().showToast("Couldn't read that image")
                return@launchOnView
            }
            val previous = game.imagePath
            repository.setGameImage(game, stored)
            if (previous != stored) Images.delete(previous)
            refresh()
        }
    }

    private fun onRemoveTimerBackgroundPressed() {
        val game = game ?: return
        Dialogs.showRemoveTimerBackgroundDialog(activity) {
            launchOnView {
                repository.setGameImage(game, null)
                Images.delete(game.imagePath)
                refresh()
            }
        }
    }

/**
     * Reloads the category's data. [clearSelection] ends the contextual selection, which is what
     * a change to the splits themselves calls for; a plain resume — coming back from another
     * app, say — leaves a selection the user was in the middle of alone.
     */
    internal fun refresh(clearSelection: Boolean = false) {
        launchOnView {
            category = repository.getCategoryByName(gameName, categoryName) ?: return@launchOnView
            game = repository.getGameById(category.gameId)
            splits = repository.getSplits(category.id)
            mAdapter?.data = splits
            mActionBar?.apply {
                title = category.gameName
                subtitle = category.name
                setDisplayHomeAsUpEnabled(true)
            }
            requireActivity().invalidateOptionsMenu()
            updateSob()
            if (clearSelection) mActionMode?.finish()
        }
    }

    private fun addSplit(name: String, position: Int, image: SplitImageChoice) {
        launchOnView {
            val added = repository.addSplit(category.id, name, position)
            applyImageChoice(added, image)
            refresh(clearSelection = true)
        }
    }

    private fun editSplit(
        split: Split,
        newName: String,
        newPBTime: Long,
        newBestTime: Long,
        newPosition: Int,
        image: SplitImageChoice
    ) {
        launchOnView {
            repository.updateSplit(split, newName, newPBTime, newBestTime)
            val position = splits.indexOfFirst { it.id == split.id }
            if (newPosition != position) {
                repository.moveSplit(split, newPosition)
            }
            applyImageChoice(split, image)
            repository.setCategoryBestTimeFromSplits(category.id)
            refresh(clearSelection = true)
        }
    }

    /** Copies the picked image into the app's storage, or clears the split's, and points the
     *  database at the result. The split has to exist first, since the file is named after it. */
    private suspend fun applyImageChoice(split: Split, image: SplitImageChoice) {
        when (image) {
            is SplitImageChoice.Unchanged -> Unit
            is SplitImageChoice.Removed -> {
                repository.setSplitImage(split, null)
                Images.delete(split.imagePath)
            }
            is SplitImageChoice.Picked -> {
                val stored = Images.store(
                    requireContext(),
                    image.uri,
                    Images.splitFileName(split.id),
                    Images.SPLIT_MAX_DIMENSION
                )
                if (stored == null) {
                    requireContext().showToast("Couldn't read that image")
                    return
                }
                repository.setSplitImage(split, stored)
                if (split.imagePath != stored) Images.delete(split.imagePath)
            }
        }
    }

    private fun removeSplits(toRemove: Collection<Long>) {
        if (toRemove.isEmpty()) return
        launchOnView {
            repository.removeSplits(toRemove)
            repository.setCategoryBestTimeFromSplits(category.id)
            refresh(clearSelection = true)
        }
    }

    private fun clearSplits() {
        launchOnView {
            repository.clearSplits(category.id)
            repository.setCategoryBestTimeFromSplits(category.id)
            refresh(clearSelection = true)
        }
    }

    private fun updateSob() {
        viewBinding.sobValueText.text = splits.sumOfBestSegments().getFormattedTime(dashIfZero = true)
    }

    private fun onClearSplitsPressed() {
        Dialogs.showClearSplitsDialog(activity) {
            clearSplits()
        }
    }

    private fun onExportLivesplitPressed() {
        launchOnView {
            val run = repository.toLssRun(category)
            pendingExport = run
            exportLivesplitFile.launch(lssFileName(run))
        }
    }

    private fun writeLivesplit(uri: Uri, run: LssRun) {
        launchOnView {
            val written = withContext(Dispatchers.IO) {
                runCatching {
                    requireContext().contentResolver.openOutputStream(uri)
                        ?.bufferedWriter()
                        ?.use { it.write(LiveSplitFile.write(run)) }
                        ?: throw IOException("Couldn't write that file")
                }
            }
            requireContext().showToast(
                getString(if (written.isSuccess) R.string.toast_export_done else R.string.toast_export_failed)
            )
        }
    }

    /** LiveSplit names its own files this way, so a name that lands next to its splits is useful. */
    private fun lssFileName(run: LssRun) =
        "${run.gameName} - ${run.categoryName}.lss"

    private fun setupActionMode() {
        mActionModeCallback = MyActionModeCallback(mAdapter!!).apply {
            onEditPressed = {
                mAdapter?.selectedItems?.singleOrNull()?.let { id ->
                    splits.firstOrNull { it.id == id }?.let { split ->
                        val controller = SplitImageController { launchSplitImagePicker() }
                        openImageController = controller
                        Dialogs.showEditSplitDialog(activity, split, splits, controller) {
                                name, newPBTime, newBestTime, newPosition, image ->
                            editSplit(split, name, newPBTime, newBestTime, newPosition, image)
                        }
                    }
                }
            }
            onDeletePressed = {
                mAdapter?.let {
                    if (it.selectedItems.isNotEmpty()) {
                        Dialogs.showRemoveSplitsDialog(activity) {
                            removeSplits(it.selectedItems)
                        }
                    }
                }
            }
            onDestroy = { mActionMode = null }
        }
    }

    private fun setupRecyclerView() {
        mAdapter = SplitAdapter(splits, activity.getComparison()).apply {
            onItemClickListener = { _, position ->
                mActionMode?.let {
                    mAdapter?.toggleItemSelected(position)
                    it.invalidate()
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

    private fun setupComparisonSpinner() {
        viewBinding.comarisonSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}

            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                mAdapter?.comparison = when (position) {
                    // Current Comparison
                    0 -> activity.getComparison()
                    // Personal Best
                    1 -> Comparison.PERSONAL_BEST
                    // Best Segments
                    2 -> Comparison.BEST_SEGMENTS
                    else -> Comparison.PERSONAL_BEST
                }
            }
        }
    }

    companion object {

        fun newInstance(gameName: String, categoryName: String) = SplitsFragment().apply {
            arguments = Bundle().also {
                it.putString(ARG_GAME_NAME, gameName)
                it.putString(ARG_CATEGORY_NAME, categoryName)
            }
        }
    }
}