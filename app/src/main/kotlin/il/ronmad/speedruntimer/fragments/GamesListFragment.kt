package il.ronmad.speedruntimer.fragments

import android.os.Bundle
import android.view.ActionMode
import android.view.View
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import il.ronmad.speedruntimer.Dialogs
import il.ronmad.speedruntimer.R
import il.ronmad.speedruntimer.TAG_CATEGORY_LIST_FRAGMENT
import il.ronmad.speedruntimer.adapters.GameAdapter
import il.ronmad.speedruntimer.data.Game
import il.ronmad.speedruntimer.databinding.FragmentGamesListBinding

class GamesListFragment : BaseFragment<FragmentGamesListBinding>(FragmentGamesListBinding::inflate) {

    private var games: List<Game> = emptyList()
    private var mAdapter: GameAdapter? = null
    private var mActionMode: ActionMode? = null
    private var mActionModeCallback: MyActionModeCallback? = null

    // Coming back from a game's categories puts this fragment back on screen without recreating
    // it, so the title it shares with them has to be restored on every resume, not just on create.
    override fun onResume() {
        super.onResume()
        mActionBar?.apply {
            title = activity.getString(R.string.app_name)
            setDisplayHomeAsUpEnabled(false)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupRecyclerView()
        setupActionMode()
        refreshList()

        fabAdd.setOnClickListener { onFabAddPressed() }
        fabAdd.show()
    }

    override fun onFabAddPressed() {
        Dialogs.showNewGameDialog(activity, games.map { it.name }) {
            launchOnView {
                repository.addGame(it)
                refreshList(clearSelection = true)
            }
        }
    }

/**
     * Reloads the games. [clearSelection] ends the contextual selection, which is what a change
     * to the games themselves calls for; a plain resume — or the activity refreshing every
     * screen after an import — leaves a selection the user was in the middle of alone.
     */
    fun refreshList(clearSelection: Boolean = false) {
        // This is also called from the activity while the fragment sits on the back stack with a
        // destroyed view, so the load runs on the fragment's lifecycle and the UI is only touched
        // when there is still a view to touch.
        launchIfViewAlive { binding ->
            games = repository.getAllGames()
            mAdapter?.data = games
            binding?.emptyList?.visibility = if (games.isEmpty()) View.VISIBLE else View.GONE
            if (clearSelection) mActionMode?.finish()
        }
    }

    private fun editGameName(game: Game, newName: String) {
        launchOnView {
            repository.renameGame(game, newName)
            refreshList(clearSelection = true)
        }
    }

    private fun removeGames(toRemove: Collection<Long>) {
        if (toRemove.isEmpty()) return
        launchOnView {
            repository.removeGames(toRemove)
            refreshList(clearSelection = true)
        }
    }

    private fun setupActionMode() {
        mActionModeCallback = MyActionModeCallback(mAdapter!!).apply {
            onEditPressed = {
                mAdapter?.selectedItems?.singleOrNull()?.let { id ->
                    games.firstOrNull { it.id == id }?.let { game ->
                        Dialogs.showEditGameDialog(activity, game, games.map { it.name }) {
                            editGameName(game, it)
                        }
                    }
                }
            }
            onDeletePressed = {
                mAdapter?.let {
                    if (it.selectedItems.isNotEmpty()) {
                        Dialogs.showDeleteGamesDialog(activity) {
                            removeGames(it.selectedItems)
                        }
                    }
                }
            }
            onDestroy = { mActionMode = null }
        }
    }

    private fun setupRecyclerView() {
        mAdapter = GameAdapter(games).apply {
            onItemClickListener = { holder, position ->
                if (mActionMode == null) {
                    val game = holder.item
                    activity.supportFragmentManager.beginTransaction()
                        .setCustomAnimations(
                            R.anim.fade_in, R.anim.fade_out,
                            R.anim.fade_in, R.anim.fade_out
                        )
                        .replace(
                            R.id.fragment_container,
                            CategoryListFragment.newInstance(game.name),
                            TAG_CATEGORY_LIST_FRAGMENT
                        )
                        .addToBackStack(null)
                        .commitAllowingStateLoss()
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
}