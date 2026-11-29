package il.ronmad.speedruntimer

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Build
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageView
import com.afollestad.materialdialogs.MaterialDialog
import com.afollestad.materialdialogs.WhichButton
import com.afollestad.materialdialogs.actions.setActionButtonEnabled
import com.afollestad.materialdialogs.customview.customView
import com.afollestad.materialdialogs.input.input
import com.afollestad.materialdialogs.list.listItemsMultiChoice
import il.ronmad.speedruntimer.adapters.SplitPositionSpinnerAdapter
import il.ronmad.speedruntimer.data.Category
import il.ronmad.speedruntimer.data.Game
import il.ronmad.speedruntimer.data.Split
import il.ronmad.speedruntimer.databinding.EditCategoryDialogBinding
import il.ronmad.speedruntimer.databinding.EditSplitDialogBinding
import il.ronmad.speedruntimer.databinding.NewCategoryDialogBinding
import il.ronmad.speedruntimer.databinding.NewGameDialogBinding
import il.ronmad.speedruntimer.databinding.NewSplitDialogBinding
import il.ronmad.speedruntimer.databinding.SplitImagePickerBinding
import il.ronmad.speedruntimer.web.SrcGame

/** What the user did with a split's picture inside the dialog. */
sealed interface SplitImageChoice {
    /** Nothing was touched, so the split keeps the picture it already had. */
    object Unchanged : SplitImageChoice

    /** A newly picked image, still at the picker's temporary uri. */
    class Picked(val uri: Uri) : SplitImageChoice

    /** The user cleared the split's picture. */
    object Removed : SplitImageChoice
}

/**
 * Drives the picture row inside a split dialog.
 *
 * The system picker is launched by the hosting fragment, which owns the activity result
 * contract, so this only keeps the pending choice and the preview in sync.
 */
internal class SplitImageController(private val onPickImage: () -> Unit) {

    private var preview: ImageView? = null
    private var removeButton: View? = null
    private var existingPath: String? = null

    var choice: SplitImageChoice = SplitImageChoice.Unchanged
        private set

    fun attach(binding: SplitImagePickerBinding, existingPath: String?) {
        preview = binding.splitImagePreview
        removeButton = binding.removeImageButton
        this.existingPath = existingPath
        binding.pickImageButton.setOnClickListener { onPickImage() }
        binding.removeImageButton.setOnClickListener {
            choice = SplitImageChoice.Removed
            render()
        }
        render()
    }

    fun onImagePicked(uri: Uri) {
        choice = SplitImageChoice.Picked(uri)
        render()
    }

    fun onImagePickCancelled() {
        choice = SplitImageChoice.Unchanged
        render()
    }

    private fun render() {
        val preview = preview ?: return
        when (val choice = choice) {
            is SplitImageChoice.Unchanged -> showExisting()
            is SplitImageChoice.Picked -> {
                // The uri is only readable while the picker's grant lasts, so it is shown
                // straight from the content resolver and only copied once the dialog is saved.
                preview.setImageURI(choice.uri)
            }
            SplitImageChoice.Removed -> preview.setImageResource(R.drawable.ic_image_black_24dp)
        }
        removeButton?.visibility = when (choice) {
            is SplitImageChoice.Removed -> View.GONE
            is SplitImageChoice.Picked -> View.VISIBLE
            is SplitImageChoice.Unchanged -> if (existingPath == null) View.GONE else View.VISIBLE
        }
    }

    private fun showExisting() {
        val preview = preview ?: return
        val bitmap = Images.load(existingPath, Images.SPLIT_MAX_DIMENSION)
        if (bitmap == null) {
            preview.setImageResource(R.drawable.ic_image_black_24dp)
        } else {
            preview.setImageBitmap(bitmap)
        }
    }
}

@SuppressLint("CheckResult")
object Dialogs {

    internal fun showNewGameDialog(
        context: Context,
        existingGameNames: Collection<String>,
        callback: (String) -> Unit
    ) {
        val newGameViewBinding = NewGameDialogBinding.inflate(LayoutInflater.from(context))
        MaterialDialog(context).show {
            title(text = "New game")
            customView(view = newGameViewBinding.root)
            newGameViewBinding.newGameInput.onTextChanged {
                setActionButtonEnabled(WhichButton.POSITIVE, !it.isNullOrBlank())
            }
            positiveButton(R.string.create) {
                if (newGameViewBinding.newGameInput.isValidForGame(existingGameNames)) {
                    callback(newGameViewBinding.newGameInput.text.toString())
                    dismiss()
                }
            }
            negativeButton(R.string.cancel) { dismiss() }
            setActionButtonEnabled(WhichButton.POSITIVE, false)
            noAutoDismiss()
        }
    }

    internal fun showNewCategoryDialog(
        context: Context,
        game: Game,
        existingCategoryNames: Collection<String>,
        callback: (String) -> Unit
    ) {
        val newCategoryViewBinding = NewCategoryDialogBinding.inflate(LayoutInflater.from(context))
        // The category and each variable are picked apart, the way speedrun.com does, and only get
        // joined into one name once the dialog is confirmed. Which variables apply depends on the
        // category, so the rows are rebuilt whenever the set of them changes.
        val variableValues = mutableMapOf<String, String>()
        var loadedGame: SrcGame? = null
        var fieldsForCategory: List<String>? = null
        MaterialDialog(context).show {
            fun refreshPositiveButton() = setActionButtonEnabled(
                WhichButton.POSITIVE,
                !newCategoryViewBinding.newCategoryInput.text.isNullOrBlank()
            )

            fun rebuildVariableFields(categoryName: String) {
                val game = loadedGame ?: return
                val variables = if (categoryName.isBlank()) {
                    game.globalVariables
                } else {
                    game.variablesFor(categoryName)
                }
                // Typing a category name rebuilds the rows on every keystroke, so they are keyed
                // on the variables they show rather than on the name: a value the user already
                // filled in must not be thrown away again while the set of variables is unchanged.
                val variableIds = variables.map { it.id }
                if (variableIds == fieldsForCategory) return
                fieldsForCategory = variableIds
                variableValues.clear()
                newCategoryViewBinding.variableFields.removeAllViews()
                variables.forEach { variable ->
                    addVariableField(newCategoryViewBinding.variableFields, variable) { text ->
                        if (text.isNullOrBlank()) {
                            variableValues.remove(variable.name)
                        } else {
                            variableValues[variable.name] = text
                        }
                    }
                }
            }

            title(text = "New category")
            customView(view = newCategoryViewBinding.root)
            newCategoryViewBinding.newCategoryInput.apply {
                setCategories(game.name)
                // speedrun.com shows the game-wide filters before a category is picked, so the
                // dialog opens with those in place.
                onGameLoaded = {
                    loadedGame = it
                    rebuildVariableFields(text.toString())
                }
                onTextChanged {
                    refreshPositiveButton()
                    rebuildVariableFields(it?.toString().orEmpty())
                }
            }
            positiveButton(R.string.create) {
                val name = newCategoryViewBinding.newCategoryInput.composedName(variableValues)
                if (newCategoryViewBinding.newCategoryInput.isValidForCategory(
                        name, existingCategoryNames
                    )
                ) {
                    callback(name)
                    dismiss()
                }
            }
            negativeButton(R.string.cancel) { dismiss() }
            setActionButtonEnabled(WhichButton.POSITIVE, false)
            noAutoDismiss()
        }
    }

    /** "Any% (Version: 1.4.0.0)", skipping the variables the user left empty. */
    private fun EditText.composedName(variableValues: Map<String, String>): String {
        val chosen = variableValues.entries.joinToString(", ") { "${it.key}: ${it.value}" }
        return if (chosen.isEmpty()) text.toString() else "$text ($chosen)"
    }

    internal fun showNewSplitDialog(
        context: Context,
        numOfExistingSplits: Int,
        existingSplitNames: Collection<String>,
        imageController: SplitImageController,
        callback: (String, Int, SplitImageChoice) -> Unit
    ) {
        val newSplitViewBinding = NewSplitDialogBinding.inflate(LayoutInflater.from(context))
        MaterialDialog(context).show {
            title(text = "New split")
            customView(view = newSplitViewBinding.root)
            newSplitViewBinding.newSplitInput.onTextChanged {
                setActionButtonEnabled(WhichButton.POSITIVE, !it.isNullOrBlank())
            }
            newSplitViewBinding.positionSpinner.apply {
                adapter = SplitPositionSpinnerAdapter(context, numOfExistingSplits + 1)
                setSelection(count - 1)
            }
            imageController.attach(newSplitViewBinding.splitImagePicker, null)
            positiveButton(R.string.create) {
                if (newSplitViewBinding.newSplitInput.isValidForSplit(existingSplitNames)) {
                    val position = newSplitViewBinding.positionSpinner.selectedItem as Int - 1
                    callback(
                        newSplitViewBinding.newSplitInput.text.toString(),
                        position,
                        imageController.choice
                    )
                    dismiss()
                }
            }
            negativeButton(R.string.cancel) { dismiss() }
            setActionButtonEnabled(WhichButton.POSITIVE, false)
            noAutoDismiss()
        }
    }

    internal fun showEditGameDialog(
        context: Context,
        game: Game,
        existingGameNames: Collection<String>,
        callback: (String) -> Unit
    ) {
        val editGameViewBinding = NewGameDialogBinding.inflate(LayoutInflater.from(context))
        MaterialDialog(context).show {
            title(text = "Edit name")
            customView(view = editGameViewBinding.root)
            editGameViewBinding.newGameInput.apply {
                setGameName(game.name)
                onTextChanged {
                    setActionButtonEnabled(WhichButton.POSITIVE, !it.isNullOrBlank())
                }
            }
            positiveButton(R.string.save) {
                val newName = editGameViewBinding.newGameInput.text.toString()
                if (newName == game.name
                    || editGameViewBinding.newGameInput.isValidForGame(existingGameNames)
                ) {
                    callback(newName)
                    dismiss()
                }
            }
            negativeButton(R.string.cancel) { dismiss() }
            noAutoDismiss()
        }
    }

    internal fun showEditCategoryDialog(
        context: Context,
        category: Category,
        siblingCategoryNames: Collection<String>,
        callback: (String, Long, Int) -> Unit
    ) {
        val editCategoryViewBinding = EditCategoryDialogBinding.inflate(LayoutInflater.from(context))
        MaterialDialog(context).show {
            title(text = "Edit category")
            customView(view = editCategoryViewBinding.root)
            editCategoryViewBinding.categoryName.apply {
                setText(category.name)
                setSelection(text.length)
                onTextChanged {
                    setActionButtonEnabled(WhichButton.POSITIVE, !it.isNullOrBlank())
                }
            }
            if (category.bestTime > 0) {
                editCategoryViewBinding.editTime.setEditTextsFromTime(category.bestTime)
            }
            editCategoryViewBinding.runCount.setText(category.runCount.toString())
            editCategoryViewBinding.editTime.clearTimeButton.setOnClickListener {
                editCategoryViewBinding.editTime.setEditTextsFromTime(0L)
            }
            positiveButton(R.string.save) {
                val newName = editCategoryViewBinding.categoryName.text.toString()
                if (newName == category.name
                    || editCategoryViewBinding.categoryName.isValidForCategory(siblingCategoryNames)
                ) {
                    val newTime = editCategoryViewBinding.editTime.getTimeFromEditTexts()
                    val newRunCountStr = editCategoryViewBinding.runCount.text.toString()
                    val newRunCount = if (newRunCountStr.isEmpty()) 0 else Integer.parseInt(newRunCountStr)
                    callback(newName, newTime, newRunCount)
                    dismiss()
                }
            }
            negativeButton(R.string.cancel) { dismiss() }
            noAutoDismiss()
        }
    }

    internal fun showEditSplitDialog(
        context: Context,
        split: Split,
        siblingSplits: List<Split>,
        imageController: SplitImageController,
        callback: (String, Long, Long, Int, SplitImageChoice) -> Unit
    ) {
        val editSplitViewBinding = EditSplitDialogBinding.inflate(LayoutInflater.from(context))
        MaterialDialog(context).show {
            title(text = "Edit split")
            customView(view = editSplitViewBinding.root)
            editSplitViewBinding.editPositionSpinner.apply {
                adapter = SplitPositionSpinnerAdapter(context, siblingSplits.size)
                setSelection(siblingSplits.indexOfFirst { it.id == split.id })
            }
            editSplitViewBinding.nameInput.apply {
                setText(split.name)
                setSelection(text.length)
                onTextChanged {
                    setActionButtonEnabled(WhichButton.POSITIVE, !it.isNullOrBlank())
                }
            }
            if (split.pbTime > 0) {
                editSplitViewBinding.editTimePB.setEditTextsFromTime(split.pbTime)
            }
            if (split.bestTime > 0) {
                editSplitViewBinding.editTimeBest.setEditTextsFromTime(split.bestTime)
            }
            editSplitViewBinding.editTimePB.clearTimeButton.setOnClickListener {
                editSplitViewBinding.editTimePB.setEditTextsFromTime(0L)
            }
            editSplitViewBinding.editTimeBest.clearTimeButton.setOnClickListener {
                editSplitViewBinding.editTimeBest.setEditTextsFromTime(0L)
            }
            imageController.attach(editSplitViewBinding.splitImagePicker, split.imagePath)
            positiveButton(R.string.save) {
                val newName = editSplitViewBinding.nameInput.text.toString()
                val existingSplitNames = siblingSplits.filter { it.id != split.id }.map { it.name }
                if (newName == split.name
                    || editSplitViewBinding.nameInput.isValidForSplit(existingSplitNames)
                ) {
                    val newPBSegmentTime = editSplitViewBinding.editTimePB.getTimeFromEditTexts()
                    val newBestSegmentTime = editSplitViewBinding.editTimeBest.getTimeFromEditTexts()
                    val position = editSplitViewBinding.editPositionSpinner.selectedItem as Int - 1
                    callback(
                        newName,
                        newPBSegmentTime,
                        newBestSegmentTime,
                        position,
                        imageController.choice
                    )
                    dismiss()
                }
            }
            negativeButton(R.string.cancel) { dismiss() }
            noAutoDismiss()
        }
    }

    @Suppress("DEPRECATION")
    internal fun showTimerActiveDialog(context: Context, fromOnResume: Boolean, callback: () -> Unit) {
        MaterialDialog(context).show {
            message(R.string.dialog_timer_active)
            positiveButton(R.string.close) { callback() }
            negativeButton(R.string.cancel) {
                if (fromOnResume) {
                    context.minimizeApp()
                }
            }
            window?.setType(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else
                    WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
            )
            if (fromOnResume) {
                cancelable(false)
                cancelOnTouchOutside(false)
            }
        }
    }

    internal fun showCloseTimerOnResumeDialog(context: Context, callback: () -> Unit) {
        MaterialDialog(context).show {
            message(R.string.dialog_close_timer_on_resume)
            positiveButton(R.string.close) { callback() }
            negativeButton(R.string.cancel) { context.minimizeApp() }
            cancelable(false)
            cancelOnTouchOutside(false)
        }
    }

    internal fun showDeleteCategoryDialog(
        context: Context,
        category: Category,
        callback: () -> Unit
    ) {
        MaterialDialog(context).show {
            title(text = "Delete ${category.gameName} ${category.name}?")
            message(text = "Your PB of ${category.bestTime.getFormattedTime()} and splits will be lost.")
            positiveButton(R.string.delete) { callback() }
            negativeButton(R.string.cancel)
        }
    }

    internal fun showDeleteCategoriesDialog(context: Context, callback: () -> Unit) {
        MaterialDialog(context).show {
            title(R.string.dialog_delete_categories)
            message(R.string.dialog_delete_categories_msg)
            positiveButton(R.string.delete) { callback() }
            negativeButton(R.string.cancel)
        }
    }

    internal fun showAddInstalledGamesDialog(
        context: Context,
        gameNames: List<String>,
        callback: (List<String>) -> Unit
    ) {
        MaterialDialog(context).show {
            title(text = "Selected games")
            listItemsMultiChoice(items = gameNames) { _, indices, items ->
                val selected = indices.map { items[it].toString() }
                if (selected.isNotEmpty()) callback(selected)
            }
            positiveButton(R.string.add)
            negativeButton(R.string.cancel)
        }
    }

    internal fun showDeleteGamesDialog(context: Context, callback: () -> Unit) {
        MaterialDialog(context).show {
            title(R.string.dialog_delete_games)
            message(R.string.dialog_delete_games_msg)
            positiveButton(R.string.delete) { callback() }
            negativeButton(R.string.cancel)
        }
    }

    internal fun showClearSplitsDialog(context: Context, callback: () -> Unit) {
        MaterialDialog(context).show {
            title(text = "Clear splits")
            message(R.string.dialog_clear_splits)
            positiveButton(R.string.ok) { callback() }
            negativeButton(R.string.cancel)
        }
    }

    internal fun showRemoveTimerBackgroundDialog(context: Context, callback: () -> Unit) {
        MaterialDialog(context).show {
            title(R.string.menu_remove_timer_background)
            message(R.string.dialog_remove_timer_background)
            positiveButton(R.string.remove) { callback() }
            negativeButton(R.string.cancel)
        }
    }

    internal fun showRemoveSplitsDialog(context: Context, callback: () -> Unit) {
        MaterialDialog(context).show {
            title(text = "Remove splits")
            message(text = "Are you sure?")
            positiveButton(R.string.ok) { callback() }
            negativeButton(R.string.cancel)
        }
    }
}