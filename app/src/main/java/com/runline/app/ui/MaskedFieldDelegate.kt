package com.runline.app.ui

import android.view.View
import android.widget.EditText
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.google.android.material.textfield.TextInputLayout

class MaskedFieldDelegate(
    wrapper: TextInputLayout,
) : TextInputLayout.AccessibilityDelegate(wrapper) {
    override fun onInitializeAccessibilityNodeInfo(
        host: View,
        info: AccessibilityNodeInfoCompat,
    ) {
        super.onInitializeAccessibilityNodeInfo(host, info)
        val length = (host as? EditText)?.text?.length ?: 0
        if (length > 0) info.text = MASK.repeat(length)
    }

    private companion object {
        const val MASK = "•"
    }
}
