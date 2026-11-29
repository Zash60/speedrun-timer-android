package il.ronmad.speedruntimer

import android.content.Context
import android.graphics.Rect
import android.view.MotionEvent
import android.util.AttributeSet
import android.view.View
import android.widget.ArrayAdapter
import androidx.appcompat.widget.AppCompatAutoCompleteTextView
import kotlinx.coroutines.*

private const val SUGGESTION_DEBOUNCE_MS = 300L
private const val ADAPTER_SETTLE_MS = 200L

/** Suggestions shown at once; a longer list scrolls inside that height. */
private const val MAX_VISIBLE_SUGGESTIONS = 4

/**
 * Shared plumbing for the speedrun.com backed autocompletes: a cancellable, debounced fetch that
 * pushes its results into an [ArrayAdapter].
 *
 * The list never opens on its own. It opens when the field is tapped, or as a result of typing in
 * it, so a dialog that loads its suggestions in the background stays quiet until it is asked for.
 */
abstract class SrcAutoCompleteView : AppCompatAutoCompleteTextView {

    constructor(context: Context) : super(context)
    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)
    constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : super(context, attrs, defStyleAttr)

    protected val scope = CoroutineScope(Dispatchers.Main)

    private var fetchJob: Job? = null
    private var suggestions: List<String> = emptyList()

    /**
     * The rows a dialog puts below this field have to stay reachable, and a list that drops down
     * over them covers them and swallows the taps meant for them, so the list opens above the
     * field instead.
     */
    override fun showDropDown() {
        val rows = (adapter?.count ?: 0).coerceIn(1, MAX_VISIBLE_SUGGESTIONS)
        val listHeight = rows * resources.getDimensionPixelSize(R.dimen.autocomplete_dropdown_row_height)
        setDropDownHeight(listHeight)
        setDropDownVerticalOffset(-(listHeight + height))
        super.showDropDown()
    }
    /**
     * A tapped field opens its list. This is driven from the touch rather than from
     * [setOnClickListener] because a click never reaches the listener inside the dialog, even
     * though the tap does land on the field.
     */
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            openSuggestions()
        }
        return super.onTouchEvent(event)
    }

    /**
     * Suggestions to show for [query]. Runs off the main thread; return empty on failure.
     * Subclasses that load their whole list up front leave this alone and let the adapter's own
     * filtering narrow it down as the user types.
     */
    protected open suspend fun fetchSuggestions(query: String): List<String> = emptyList()

    /**
     * Debounces before searching for [query], then opens the list. A search already in flight is
     * cancelled first, so a fast typist doesn't get a stale list back.
     */
    protected fun searchSuggestions(query: String) {
        fetchJob?.cancel()
        if (query.isBlank()) return
        fetchJob = scope.launch {
            delay(SUGGESTION_DEBOUNCE_MS)
            present(withContext(Dispatchers.IO) { fetchSuggestions(query) }, open = true)
            fetchJob = null
        }
    }

    /** Loads [suggestions] into the field without opening the list. */
    protected fun loadSuggestions(suggestions: List<String>) {
        fetchJob?.cancel()
        fetchJob = scope.launch {
            present(suggestions, open = false)
            fetchJob = null
        }
    }

    /**
     * Opens the list for a tapped field. Once typing has filtered the list down this is the only
     * way to see it whole again, and on a field that was never typed into there is nothing to
     * show, so whatever it holds is looked up instead.
     */
    private fun openSuggestions() {
        if (suggestions.isNotEmpty()) {
            // Already loaded, so it goes up straight away: waiting here loses the race with the
            // keyboard, which is already on its way up by then.
            showDropDown()
            return
        }
        val query = text.toString()
        if (query.isBlank()) return
        fetchJob?.cancel()
        fetchJob = scope.launch {
            present(withContext(Dispatchers.IO) { fetchSuggestions(query) }, open = true)
            fetchJob = null
        }
    }

    private suspend fun present(suggestions: List<String>, open: Boolean) {
        if (!currentCoroutineContext().isActive) return
        this.suggestions = suggestions
        setAdapter(ArrayAdapter(context, R.layout.autocomplete_dropdown_item, suggestions))
        delay(ADAPTER_SETTLE_MS)  // Weird stuff happens without this.
        if (open && isShown && suggestions.isNotEmpty()) showDropDown()
    }

    protected fun cancelPendingFetch() {
        fetchJob?.cancel()
        fetchJob = null
    }

    override fun onFocusChanged(focused: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(focused, direction, previouslyFocusedRect)

        if (windowVisibility != View.VISIBLE) {
            return
        }
        if (!focused) {
            dismissDropDown()
        }
    }

    override fun enoughToFilter() = true

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancelPendingFetch()
    }
}
