package com.arcturus.browser.search

/**
 * The suggestion choices.
 *
 * Created by anthonycr on 2/19/18.
 */
enum class Suggestions(val index: Int) {
    NONE(0),
    GOOGLE(1),
    DUCK(2),
    BAIDU(3),
    NAVER(4);

    companion object {
        fun from(value: Int): Suggestions = entries.firstOrNull { it.index == value } ?: DUCK
    }
}
