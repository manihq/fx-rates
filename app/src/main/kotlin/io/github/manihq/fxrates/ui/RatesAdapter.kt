package io.github.manihq.fxrates.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import io.github.manihq.fxrates.R
import io.github.manihq.fxrates.databinding.ItemRateBinding
import io.github.manihq.fxrates.domain.Trend

/**
 * Rate rows. Built for a list that refreshes every 1.5 s:
 * - `ListAdapter` computes the diff on a background thread (AsyncListDiffer), never on main.
 * - A row whose currency stays the same but whose numbers changed is re-bound with a payload:
 *   only the amount, rate and trend views are touched, and there is no change animation.
 * - Stable ids let RecyclerView keep each view attached to its currency.
 * - [RateRowUi] arrives pre-formatted, so binding allocates nothing and formats nothing.
 * - The click listener is created once per view holder, not once per bind.
 */
class RatesAdapter(private val onRowClick: (code: String) -> Unit) : ListAdapter<RateRowUi, RatesAdapter.Holder>(Diff) {

    init {
        setHasStableIds(true)
    }

    private var colors: TrendColors? = null

    override fun getItemId(position: Int): Long = stableId(getItem(position).code)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val context = parent.context
        val trendColors = colors ?: TrendColors(
            up = ContextCompat.getColor(context, R.color.trend_up),
            down = ContextCompat.getColor(context, R.color.trend_down),
            upDescription = context.getString(R.string.trend_up),
            downDescription = context.getString(R.string.trend_down),
        ).also { colors = it }
        val binding = ItemRateBinding.inflate(LayoutInflater.from(context), parent, false)
        return Holder(binding, trendColors).also { holder ->
            binding.root.setOnClickListener {
                val position = holder.bindingAdapterPosition
                if (position != RecyclerView.NO_POSITION) onRowClick(getItem(position).code)
            }
        }
    }

    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(getItem(position))

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isEmpty()) holder.bind(getItem(position)) else holder.bindValues(getItem(position))
    }

    class Holder(private val binding: ItemRateBinding, private val colors: TrendColors) : RecyclerView.ViewHolder(binding.root) {

        fun bind(row: RateRowUi) {
            binding.flag.text = row.flag
            binding.code.text = row.code
            binding.name.text = row.name
            bindValues(row)
        }

        fun bindValues(row: RateRowUi) {
            binding.amount.text = row.amountText
            binding.rate.text = row.rateText
            when (row.trend) {
                Trend.UP -> {
                    binding.trend.text = ARROW_UP
                    binding.trend.setTextColor(colors.up)
                    binding.trend.contentDescription = colors.upDescription
                }
                Trend.DOWN -> {
                    binding.trend.text = ARROW_DOWN
                    binding.trend.setTextColor(colors.down)
                    binding.trend.contentDescription = colors.downDescription
                }
                Trend.FLAT -> {
                    binding.trend.text = ""
                    binding.trend.contentDescription = null
                }
            }
        }
    }

    class TrendColors(val up: Int, val down: Int, val upDescription: String, val downDescription: String)

    private object Diff : DiffUtil.ItemCallback<RateRowUi>() {
        override fun areItemsTheSame(oldItem: RateRowUi, newItem: RateRowUi) = oldItem.code == newItem.code
        override fun areContentsTheSame(oldItem: RateRowUi, newItem: RateRowUi) = oldItem == newItem
        override fun getChangePayload(oldItem: RateRowUi, newItem: RateRowUi): Any? =
            if (oldItem.name == newItem.name && oldItem.flag == newItem.flag) PAYLOAD_VALUES else null
    }

    companion object {
        private const val ARROW_UP = "▲"
        private const val ARROW_DOWN = "▼"
        private val PAYLOAD_VALUES = Any()

        /** Packs a 3-letter code into a unique id (String.hashCode could collide in general). */
        internal fun stableId(code: String): Long = code.fold(0L) { acc, c -> acc * 65_536 + c.code }
    }
}
