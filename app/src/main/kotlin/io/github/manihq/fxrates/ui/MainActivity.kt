package io.github.manihq.fxrates.ui

import android.content.res.ColorStateList
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.SimpleItemAnimator
import io.github.manihq.fxrates.R
import io.github.manihq.fxrates.databinding.ActivityMainBinding
import kotlinx.coroutines.launch

/**
 * Binds [RatesUiState] to views and forwards input to the ViewModel. It formats nothing and
 * computes nothing: every string arrives ready from the Default dispatcher, and only views
 * whose value actually changed are touched (setText on an unchanged TextView still requests
 * a layout pass).
 */
class MainActivity : AppCompatActivity() {

    private val viewModel: RatesViewModel by viewModels { RatesViewModel.Factory }
    private lateinit var binding: ActivityMainBinding
    private lateinit var adapter: RatesAdapter
    private var rendered: RatesUiState? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyWindowInsets()

        adapter = RatesAdapter(viewModel::onBaseSelected)
        binding.list.apply {
            layoutManager = LinearLayoutManager(context)
            adapter = this@MainActivity.adapter
            setHasFixedSize(true)
            // Values change in place every poll; a cross-fade per row would only cost frames.
            (itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
        }

        // The EditText restores its own text after rotation; seed it only on a fresh start
        // (including after process death, from the SavedStateHandle).
        if (savedInstanceState == null) binding.amountInput.setText(viewModel.initialAmountText)
        binding.amountInput.doAfterTextChanged { viewModel.onAmountChanged(it?.toString().orEmpty()) }
        binding.searchInput.doAfterTextChanged { viewModel.onQueryChanged(it?.toString().orEmpty()) }

        // Collect only while visible. Leaving the screen stops collection, and the ViewModel
        // stops polling 5 s later: no network or CPU work in the background.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect(::render)
            }
        }
    }

    private fun render(state: RatesUiState) {
        val old = rendered
        rendered = state

        if (old?.base != state.base) {
            binding.baseFlag.text = state.base.flag
            binding.baseCode.text = state.base.code
            binding.baseName.text = state.base.name
            binding.amountLayout.suffixText = state.base.code
        }
        if (old?.rows != state.rows) adapter.submitList(state.rows)
        if (old?.amountValid != state.amountValid) {
            binding.amountLayout.error = if (state.amountValid) null else getString(R.string.invalid_amount)
        }
        if (old?.status != state.status || old?.checkedAtText != state.checkedAtText || old?.ratesDateText != state.ratesDateText) {
            renderStatus(state)
        }

        binding.progress.isVisible = state.status == Status.LOADING && state.rows.isEmpty()
        val emptyText = when {
            state.noMatches -> getString(R.string.no_matches)
            state.status == Status.OFFLINE && state.rows.isEmpty() -> getString(R.string.offline_no_data)
            else -> null
        }
        binding.emptyText.isVisible = emptyText != null
        if (emptyText != null && binding.emptyText.text != emptyText) binding.emptyText.text = emptyText
    }

    private fun renderStatus(state: RatesUiState) {
        val (text, colorRes) = when (state.status) {
            Status.LOADING -> getString(R.string.status_loading) to R.color.status_loading
            Status.LIVE -> getString(R.string.status_live, state.checkedAtText, state.ratesDateText) to R.color.status_live
            Status.OFFLINE ->
                if (state.checkedAtText != null) {
                    getString(R.string.status_offline_stale, state.checkedAtText) to R.color.status_offline
                } else {
                    getString(R.string.status_offline) to R.color.status_offline
                }
        }
        binding.statusText.text = text
        binding.statusDot.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, colorRes))
    }

    private fun applyWindowInsets() {
        val listBottomPadding = binding.list.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.updatePadding(left = bars.left, top = bars.top, right = bars.right)
            binding.list.updatePadding(bottom = listBottomPadding + maxOf(bars.bottom, ime.bottom))
            insets
        }
    }
}
