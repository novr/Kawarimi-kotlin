package io.github.novr.kawarimi.henge

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import io.github.novr.kawarimi.core.OverrideRule
import io.github.novr.kawarimi.core.ResponseOption

internal class HengeDialog(
    private val activity: Activity,
    private val controller: HengeController,
    private val scenarios: HengeScenarios,
    private val onDismiss: (() -> Unit)? = null,
) {
    private val scenarioList = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val listScroll =
        ScrollView(activity).apply {
            addView(
                LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(scenarioList)
                    addView(list)
                },
            )
        }
    private val searchField =
        EditText(activity).apply {
            hint = "Search endpoints or methods"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        }
    private val applySearch =
        Runnable {
            render()
            listScroll.scrollTo(0, 0)
        }

    fun show() {
        val root =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                val pad = (16 * activity.resources.displayMetrics.density).toInt()
                setPadding(pad, pad, pad, pad)
                addView(searchField)
                addView(listScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            }
        searchField.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

                override fun afterTextChanged(s: Editable?) {
                    searchField.removeCallbacks(applySearch)
                    searchField.postDelayed(applySearch, SEARCH_DELAY_MILLIS)
                }
            },
        )
        render()
        val dialog =
            AlertDialog.Builder(activity)
                .setTitle("Kawarimi")
                .setView(root)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Reset", null)
                .create()
        // The search field takes initial focus, which could otherwise open the keyboard over the list.
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                controller.reset()
                render()
            }
        }
        dialog.setOnDismissListener {
            searchField.removeCallbacks(applySearch)
            onDismiss?.invoke()
        }
        dialog.show()
    }

    private fun render() {
        val filter = HengeFilter(searchField.text.toString())
        val operations = controller.operations().filter(filter::matches)
        val extras = controller.extraRules().filter(filter::matches)
        renderScenarios()
        list.removeAllViews()
        if (scenarioList.childCount > 0 && operations.isNotEmpty()) list.addView(sectionTitle("Operations"))
        operations.forEach { state -> list.addView(operationRow(state)) }
        if (extras.isNotEmpty()) {
            list.addView(sectionTitle("Other rules"))
            extras.forEach { extra -> list.addView(extraRow(extra)) }
        }
        if (operations.isEmpty() && extras.isEmpty() && scenarioList.childCount == 0) {
            list.addView(TextView(activity).apply { text = "No matches" })
        }
    }

    private fun renderScenarios() {
        val states = scenarios.states().filter(HengeFilter(searchField.text.toString())::matches)
        scenarioList.removeAllViews()
        if (states.isEmpty()) return
        scenarioList.addView(sectionTitle("Scenarios"))
        states.forEach { scenarioList.addView(scenarioRow(it)) }
    }

    private fun scenarioRow(state: HengeScenarioState): LinearLayout =
        LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (8 * activity.resources.displayMetrics.density).toInt()
            setPadding(0, pad, 0, pad)
            addView(
                TextView(activity).apply {
                    text = state.scenario.scenarioId
                    setTypeface(typeface, Typeface.BOLD)
                },
            )
            state.scenario.description?.trim()?.takeIf { it.isNotEmpty() }?.let { description ->
                addView(
                    TextView(activity).apply {
                        text = description
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                    },
                )
            }
            addView(
                TextView(activity).apply {
                    text = "${state.enabledTargetCount}/${state.targetCount} enabled, initial: ${state.scenario.initial}"
                },
            )
            state.steps.forEach { step -> addView(TextView(activity).apply { text = stepLabel(step) }) }
            addView(
                LinearLayout(activity).apply {
                    addView(
                        button("Enable", state.canEnable) {
                            scenarios.enable(state.scenario)
                            render()
                        },
                    )
                    addView(
                        button("Disable", state.canDisable) {
                            scenarios.disable(state.scenario)
                            render()
                        },
                    )
                },
            )
        }

    private fun stepLabel(step: HengeScenarioStep): String =
        buildString {
            append(if (step.rule?.enabled == true) "● " else "○ ").append(step.case.kawarimiId)
            step.case.next?.let { append(" → ").append(it) }
            append(": ")
            val rule = step.rule
            if (rule == null) {
                append("no rule ").append(step.case.ruleId)
            } else {
                append(rule.matcher.method).append(' ').append(rule.pathLabel())
            }
        }

    private fun button(label: String, enabled: Boolean = true, onClick: () -> Unit): Button =
        Button(activity).apply {
            text = label
            isEnabled = enabled
            setOnClickListener { onClick() }
        }

    private fun edit(rule: OverrideRule?) {
        if (rule != null) HengeResponseEditor(activity, controller, rule, onSaved = ::render).show()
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
                    setOnCheckedChangeListener { _, checked ->
                        controller.setEnabled(state.operationId, checked)
                        list.post { render() }
                    }
                },
            )
            if (state.options.size > 1 || state.custom) {
                val labels = state.options.map { optionLabel(it) } + listOfNotNull("Custom".takeIf { state.custom })
                val spinner =
                    Spinner(activity).apply {
                        adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, labels)
                        val index =
                            if (state.custom) state.options.size else state.options.indexOf(state.selectedOption).coerceAtLeast(0)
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
                                    val option = state.options.getOrNull(position) ?: return
                                    controller.selectOption(state.operationId, option)
                                    // Posted because rendering removes this spinner from the layout.
                                    list.post { render() }
                                }

                                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                            }
                        setSelection(index, false)
                    }
                addView(spinner)
            }
            addView(button("Edit") { edit(controller.operationRule(state.operationId)) })
        }

    private fun extraRow(extra: HengeExtraRuleState): LinearLayout =
        LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                TextView(activity).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    text = "${extra.method} ${extra.path}\n${extra.ruleId}"
                },
            )
            addView(
                Switch(activity).apply {
                    isChecked = extra.enabled
                    setOnCheckedChangeListener { _, checked ->
                        controller.setExtraEnabled(extra.ruleId, checked)
                        list.post { render() }
                    }
                },
            )
            addView(button("Edit") { edit(controller.rule(extra.ruleId)) })
        }

    private fun optionLabel(option: ResponseOption): String =
        buildString {
            append(option.statusCode)
            option.example?.let { append(" / ").append(it) }
            if (option.responseKey != option.statusCode.toString()) append(" (").append(option.responseKey).append(")")
        }

    private companion object {
        const val SEARCH_DELAY_MILLIS = 150L
    }
}
