package io.github.novr.kawarimi.henge

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Rect
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.JsonReader
import android.util.JsonToken
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import io.github.novr.kawarimi.core.MockFailureMode
import io.github.novr.kawarimi.core.OverrideRule
import java.io.IOException
import java.io.StringReader

internal class HengeResponseEditor(
    private val activity: Activity,
    private val controller: HengeController,
    private val rule: OverrideRule,
    private val onSaved: () -> Unit,
) {
    private val response = rule.response
    private val statusField = numberField(response.statusCode.toString())
    private val delayField = numberField(response.delayMillis.takeIf { it > 0 }?.toString().orEmpty())
    private val failureModes = listOf(null) + MockFailureMode.entries
    private val failureModeSpinner =
        Spinner(activity).apply {
            adapter =
                ArrayAdapter(
                    activity,
                    android.R.layout.simple_spinner_dropdown_item,
                    failureModes.map(::failureModeLabel),
                )
            setSelection(failureModes.indexOf(response.failureMode))
        }
    private val bodyField =
        EditText(activity).apply {
            inputType =
                InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
            typeface = Typeface.MONOSPACE
            gravity = Gravity.TOP or Gravity.START
            minLines = 6
            setText(String(response.bodyBytes()))
        }
    private val jsonWarning = TextView(activity).apply { text = "Invalid JSON" }
    private val errorView = TextView(activity).apply { setTypeface(typeface, Typeface.BOLD) }
    private val checkJson = Runnable { jsonWarning.visibility = if (isInvalidJson()) View.VISIBLE else View.GONE }

    fun show() {
        val form =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                val pad = (16 * activity.resources.displayMetrics.density).toInt()
                setPadding(pad, pad, pad, pad)
                addField("Status", statusField)
                addField("Delay (ms)", delayField)
                addField("Failure mode (overrides status, body and delay)", failureModeSpinner)
                addField("Body", bodyField)
                addView(jsonWarning)
                addView(errorView)
            }
        bodyField.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

                override fun afterTextChanged(s: Editable?) {
                    bodyField.removeCallbacks(checkJson)
                    bodyField.postDelayed(checkJson, JSON_CHECK_DELAY_MILLIS)
                }
            },
        )
        checkJson.run()
        val dialog =
            AlertDialog.Builder(activity)
                .setTitle("${rule.matcher.method} ${rule.pathLabel()} (${rule.id})")
                .setView(ScrollView(activity).apply { addView(form) })
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Save", null)
                .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        // Set after showing: a listener passed to the builder would close the dialog even when saving fails.
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val error = save()
                if (error == null) {
                    dialog.dismiss()
                    onSaved()
                } else {
                    errorView.text = error
                    errorView.requestRectangleOnScreen(Rect(0, 0, errorView.width, errorView.height))
                }
            }
        }
        dialog.setOnDismissListener { bodyField.removeCallbacks(checkJson) }
        dialog.show()
    }

    private fun save(): String? {
        val statusCode = statusField.text.toString().toIntOrNull() ?: return "Status must be a number"
        val delayText = delayField.text.toString()
        val delayMillis = if (delayText.isEmpty()) 0L else delayText.toLongOrNull() ?: return "Delay must be a number"
        return controller
            .saveResponse(
                rule = rule,
                statusCode = statusCode,
                body = bodyField.text.toString(),
                delayMillis = delayMillis,
                failureMode = failureModes[failureModeSpinner.selectedItemPosition],
            ).takeIf { it.isNotEmpty() }
            ?.joinToString("\n") { it.message }
    }

    private fun isInvalidJson(): Boolean {
        val contentType = response.contentType
        if (contentType != null && !contentType.contains("json", ignoreCase = true)) return false
        val text = bodyField.text.toString()
        if (text.isBlank()) return false
        return try {
            JsonReader(StringReader(text)).use { reader ->
                reader.skipValue()
                reader.peek() != JsonToken.END_DOCUMENT
            }
        } catch (_: IOException) {
            true
        }
    }

    private fun numberField(value: String): EditText =
        EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setText(value)
        }

    private fun LinearLayout.addField(label: String, field: View) {
        addView(TextView(activity).apply { text = label })
        field.contentDescription = label
        addView(field)
    }

    private fun failureModeLabel(mode: MockFailureMode?): String =
        when (mode) {
            null -> "None"
            MockFailureMode.HANG -> "Hang"
            MockFailureMode.CONNECTION_CLOSE -> "Connection close"
        }

    private companion object {
        const val JSON_CHECK_DELAY_MILLIS = 150L
    }
}
