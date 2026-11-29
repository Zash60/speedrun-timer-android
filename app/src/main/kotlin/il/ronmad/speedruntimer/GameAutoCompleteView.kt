package il.ronmad.speedruntimer

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.util.AttributeSet
import il.ronmad.speedruntimer.web.Failure
import il.ronmad.speedruntimer.web.Src
import il.ronmad.speedruntimer.web.Success
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Suggests game titles from speedrun.com as the user types. */
class GameAutoCompleteView : SrcAutoCompleteView {

    constructor(context: Context) : super(context)
    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)
    constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : super(context, attrs, defStyleAttr)

    private var suppressSearch = false

    private val textWatcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            if (!suppressSearch) {
                searchSuggestions(s?.toString().orEmpty())
            }
        }

        override fun afterTextChanged(s: Editable?) {}
    }

    init {
        addTextChangedListener(textWatcher)
    }

    /** Prefills the field without searching for what was put in it. */
    fun setGameName(name: String) {
        suppressSearch = true
        setText(name)
        setSelection(name.length)
        suppressSearch = false
    }

    override suspend fun fetchSuggestions(query: String): List<String> {
        return when (val games = Src().searchGames(query)) {
            is Success -> games.value
            is Failure -> emptyList()
        }
    }
}
