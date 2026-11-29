package com.arcturus.browser.search

import android.content.Context
import android.util.AttributeSet
import androidx.appcompat.R
import androidx.appcompat.widget.AppCompatAutoCompleteTextView

class SearchView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = R.attr.autoCompleteTextViewStyle
) : AppCompatAutoCompleteTextView(context, attrs, defStyleAttr) {

    /**
     * When true, filtered rows render in the inline list that is part of the
     * same search card, so the framework dropdown popup stays hidden.
     */
    var inlineSuggestionsEnabled: Boolean = false

    override fun showDropDown() {
        if (inlineSuggestionsEnabled) return
        super.showDropDown()
    }

    init {
        setSelectAllOnFocus(true)
    }
}
