package il.ronmad.speedruntimer.adapters

import android.view.View
import androidx.recyclerview.widget.RecyclerView
import androidx.viewbinding.ViewBinding
import il.ronmad.speedruntimer.R
import il.ronmad.speedruntimer.adapters.BaseRecyclerViewAdapter.BaseViewHolder

abstract class BaseRecyclerViewAdapter<T : Any, V : ViewBinding>(
    items: List<T>,
    private val idOf: (T) -> Long
) :
    RecyclerView.Adapter<BaseViewHolder<T, V>>() {

    var data: List<T> = items
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    var onItemClickListener: ((BaseViewHolder<T, V>, Int) -> Unit)? = null
    var onItemLongClickListener: ((BaseViewHolder<T, V>, Int) -> Boolean)? = null

    var selectedItems: Set<Long> = setOf()

    operator fun get(position: Int) = data[position]

    override fun getItemCount() = data.size

    override fun getItemId(position: Int) = idOf(data[position])

    override fun onBindViewHolder(holder: BaseViewHolder<T, V>, position: Int) {
        val item = data[position]
        holder.item = item

        setItemBackground(holder.viewBinding.root, position)

        holder.viewBinding.root.setOnClickListener { onItemClickListener?.invoke(holder, position) }
        holder.viewBinding.root.setOnLongClickListener {
            onItemLongClickListener?.invoke(holder, position) ?: false
        }
    }

    abstract fun onItemMoved(oldPos: Int, newPos: Int)

    abstract fun onItemEdited(position: Int)

    fun onItemAdded(position: Int = itemCount) {
        notifyItemInserted(position)
    }

    fun toggleItemSelected(position: Int) {
        val id = getItemId(position)
        selectedItems = if (isItemSelected(position)) selectedItems - id else selectedItems + id
        onItemEdited(position)
    }

    private fun isItemSelected(position: Int) = selectedItems.contains(getItemId(position))

    fun clearSelections() {
        selectedItems = setOf()
        notifyDataSetChanged()
    }

    private fun setItemBackground(itemView: View, position: Int) {
        itemView.setBackgroundResource(
            if (isItemSelected(position)) R.color.colorHighlightedListItem
            else android.R.color.transparent
        )
    }

    open class BaseViewHolder<T : Any, V : ViewBinding>(val viewBinding: V) :
        RecyclerView.ViewHolder(viewBinding.root) {
        lateinit var item: T
    }
}