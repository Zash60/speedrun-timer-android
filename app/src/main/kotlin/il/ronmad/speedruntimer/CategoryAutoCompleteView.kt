package il.ronmad.speedruntimer

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import il.ronmad.speedruntimer.web.Failure
import il.ronmad.speedruntimer.web.Src
import il.ronmad.speedruntimer.web.SrcGame
import il.ronmad.speedruntimer.web.Success
import il.ronmad.speedruntimer.web.SrcVariable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Suggests the categories of a speedrun.com game. */
class CategoryAutoCompleteView : SrcAutoCompleteView {

    constructor(context: Context) : super(context)
    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)
    constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : super(context, attrs, defStyleAttr)

    private var setCategoriesJob: Job? = null
    private val defaultCategories: List<String>
        get() = listOf("Any%", "100%", "Low%")

    /**
     * The game as speedrun.com describes it, handed over so the caller can offer a field per
     * variable the way the site does, instead of folding them into the category's name.
     */
    var onGameLoaded: ((SrcGame) -> Unit)? = null

    internal fun setCategories(gameName: String) {
        setCategoriesJob?.cancel()
        setCategoriesJob = scope.launch {
            when (val game = withContext(Dispatchers.IO) { Src().fetchGameData(gameName) }) {
                is Success -> {
                    loadSuggestions(game.value.categories.map { it.name })
                    onGameLoaded?.invoke(game.value)
                }
                is Failure -> loadSuggestions(defaultCategories)
            }
            setCategoriesJob = null
        }
    }
}

/**
 * The variables that make up the leaderboards of [category]: the ones applying to the whole game
 * plus the ones restricted to that category. This is the set speedrun.com shows as filters once a
 * category is picked.
 */
fun SrcGame.variablesFor(category: String): List<SrcVariable> {
    val categoryVariables = categories
            .firstOrNull { it.name == category }
            ?.subCategories
            .orEmpty()
    return (globalVariables + categoryVariables).distinctBy { it.id }
}

/**
 * One labelled row per variable, offering that variable's values. Built at runtime because which
 * variables apply is only known once speedrun.com has answered, and changes with the category.
 */
fun addVariableField(
    container: LinearLayout,
    variable: SrcVariable,
    onTextChanged: (String?) -> Unit
) {
    val row = LinearLayout(container.context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }

    val label = TextView(container.context).apply {
        text = variable.name
        setPadding(8, 8, 8, 8)
        maxLines = 2
    }
    row.addView(
        label,
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    )

    val input = VariableValueView(container.context).apply {
        hint = variable.name
        setValues(variable.values.map { it.label }.filterNot { it.isPlaceholderLabel() })
        onTextChanged { onTextChanged(it?.toString()) }
    }
    row.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f))

    container.addView(row)
}

/** Offers the values of a single variable; there is nothing to look up. */
private class VariableValueView(context: Context) : SrcAutoCompleteView(context) {

    fun setValues(values: List<String>) {
        loadSuggestions(values)
    }
}

/**
 * Games pad a variable with a value that is an instruction rather than a leaderboard, such as
 * Celeste's "Please select the right version." or Granny's "Select the correct version". Nothing
 * in the JSON flags them, so they are matched on reading like a sentence: an instruction opener, or
 * a space and sentence punctuation. Real values ("Practice", "Super Mario World", "1.7.9") aren't.
 */
fun String.isPlaceholderLabel(): Boolean {
    val firstWord = trim().lowercase().substringBefore(' ')
    return firstWord in INSTRUCTION_OPENERS || (contains(' ') && last() in ".!?")
}

private val INSTRUCTION_OPENERS = setOf("please", "select", "choose", "pick", "n/a")
