package il.ronmad.speedruntimer.adapters

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import il.ronmad.speedruntimer.Comparison
import il.ronmad.speedruntimer.Images
import il.ronmad.speedruntimer.R
import il.ronmad.speedruntimer.data.Split
import il.ronmad.speedruntimer.data.hasTime
import il.ronmad.speedruntimer.data.splitTimeOf
import il.ronmad.speedruntimer.databinding.SplitListItemBinding
import il.ronmad.speedruntimer.getFormattedTime

private typealias SplitViewHolder = BaseRecyclerViewAdapter.BaseViewHolder<Split, SplitListItemBinding>

class SplitAdapter(splits: List<Split>, comparison: Comparison = Comparison.PERSONAL_BEST) :
    BaseRecyclerViewAdapter<Split, SplitListItemBinding>(splits, { it.id }) {

    var comparison: Comparison = comparison
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    init {
        setHasStableIds(true)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        SplitViewHolder(SplitListItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: SplitViewHolder, position: Int) {
        super.onBindViewHolder(holder, position)
        holder.apply {
            val split = item
            viewBinding.nameText.text = split.name
            viewBinding.segmentDurationText.text = when (comparison) {
                Comparison.PERSONAL_BEST -> split.pbTime.getFormattedTime(dashIfZero = true)
                Comparison.BEST_SEGMENTS -> split.bestTime.getFormattedTime(dashIfZero = true)
            }
            // The time of a split is where it was reached, so it only exists once every split
            // before it has one too: a run that never reached this split shows nothing.
            val reached = data.take(position + 1).all { it.hasTime(comparison) }
            viewBinding.splitTimeText.text =
                if (reached) data.splitTimeOf(split, comparison).getFormattedTime(dashIfZero = true)
                else "-"
            bindSplitImage(viewBinding.splitImage, split.imagePath)
        }
    }

    private fun bindSplitImage(imageView: ImageView, path: String?) {
        imageView.tag = path
        if (path == null) {
            imageView.setImageDrawable(null)
            imageView.visibility = View.GONE
            return
        }
        imageView.visibility = View.VISIBLE
        val maxSize = imageView.resources.getDimensionPixelSize(R.dimen.split_thumbnail_size)
        Images.loadInto(imageView, path, maxSize)
    }

    override fun onItemMoved(oldPos: Int, newPos: Int) {
        notifyItemMoved(oldPos, newPos)
    }

    override fun onItemEdited(position: Int) {
        notifyItemRangeChanged(position, itemCount - position)
    }
}