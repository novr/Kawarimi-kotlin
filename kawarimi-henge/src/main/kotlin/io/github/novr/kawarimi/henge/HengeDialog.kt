package io.github.novr.kawarimi.henge

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import io.github.novr.kawarimi.core.ResponseOption

internal class HengeDialog(
    private val activity: Activity,
    private val controller: HengeController,
    private val onDismiss: (() -> Unit)? = null,
) {
    fun show() {
        val root = ScrollView(activity)
        val column =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                val pad = (16 * activity.resources.displayMetrics.density).toInt()
                setPadding(pad, pad, pad, pad)
            }
        root.addView(column)
        render(column)
        val dialog =
            AlertDialog.Builder(activity)
                .setTitle("Kawarimi")
                .setView(root)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Reset", null)
                .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                controller.reset()
                render(column)
            }
        }
        onDismiss?.let { callback -> dialog.setOnDismissListener { callback() } }
        dialog.show()
    }

    private fun render(column: LinearLayout) {
        column.removeAllViews()
        controller.operations().forEach { state -> column.addView(operationRow(state)) }
        val extras = controller.extraRules()
        if (extras.isNotEmpty()) {
            column.addView(sectionTitle("Other rules"))
            extras.forEach { extra -> column.addView(extraRow(extra)) }
        }
    }

    private fun sectionTitle(text: String): TextView =
        TextView(activity).apply {
            this.text = text
            setTypeface(typeface, Typeface.BOLD)
            val top = (12 * activity.resources.displayMetrics.density).toInt()
            setPadding(0, top, 0, 0)
        }

    private fun operationRow(state: HengeOperationState): LinearLayout =
        LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (8 * activity.resources.displayMetrics.density).toInt()
            setPadding(0, pad, 0, pad)
            addView(
                TextView(activity).apply {
                    text = "${state.method} ${state.path}"
                    setTypeface(typeface, Typeface.BOLD)
                },
            )
            val hint =
                buildString {
                    if (state.custom) append("custom ")
                    state.effectiveRuleId?.let { append("(matches: $it)") }
                }
            if (hint.isNotBlank()) {
                addView(TextView(activity).apply { this.text = hint.trim() })
            }
            addView(
                Switch(activity).apply {
                    text = "Mock enabled"
                    isChecked = state.enabled
                    setOnCheckedChangeListener { _, checked -> controller.setEnabled(state.operationId, checked) }
                },
            )
            if (state.options.size > 1) {
                val labels = state.options.map { optionLabel(it) }
                val spinner =
                    Spinner(activity).apply {
                        adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, labels)
                        val index = state.selectedOption?.let { selected -> state.options.indexOf(selected).coerceAtLeast(0) } ?: 0
                        // Spinner posts its initial selection after layout, so compare positions instead of
                        // relying on a flag cleared right after setSelection.
                        var currentPosition = index
                        onItemSelectedListener =
                            object : android.widget.AdapterView.OnItemSelectedListener {
                                override fun onItemSelected(
                                    parent: android.widget.AdapterView<*>?,
                                    view: android.view.View?,
                                    position: Int,
                                    id: Long,
                                ) {
                                    if (position == currentPosition) return
                                    currentPosition = position
                                    controller.selectOption(state.operationId, state.options[position])
                                }

                                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                            }
                        setSelection(index, false)
                    }
                addView(spinner)
            }
        }

    private fun extraRow(extra: HengeExtraRuleState): LinearLayout =
        LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                TextView(activity).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    text = "${extra.method} ${extra.path}"
                },
            )
            addView(
                Switch(activity).apply {
                    isChecked = extra.enabled
                    setOnCheckedChangeListener { _, checked -> controller.setExtraEnabled(extra.ruleId, checked) }
                },
            )
        }

    private fun optionLabel(option: ResponseOption): String =
        buildString {
            append(option.statusCode)
            option.example?.let { append(" / ").append(it) }
            if (option.responseKey != option.statusCode.toString()) append(" (").append(option.responseKey).append(")")
        }
}