package com.arcturus.browser.search

import com.arcturus.browser.browser.di.SuggestionsClient
import com.arcturus.browser.log.Logger
import com.arcturus.browser.preference.UserPreferences
import com.arcturus.browser.search.engine.AskSearch
import com.arcturus.browser.search.engine.BaiduSearch
import com.arcturus.browser.search.engine.BaseSearchEngine
import com.arcturus.browser.search.engine.BingSearch
import com.arcturus.browser.search.engine.CustomSearch
import com.arcturus.browser.search.engine.DuckLiteSearch
import com.arcturus.browser.search.engine.DuckSearch
import com.arcturus.browser.search.engine.GoogleSearch
import com.arcturus.browser.search.engine.NaverSearch
import com.arcturus.browser.search.engine.StartPageMobileSearch
import com.arcturus.browser.search.engine.StartPageSearch
import com.arcturus.browser.search.engine.YahooSearch
import com.arcturus.browser.search.engine.YandexSearch
import com.arcturus.browser.search.suggestions.BaiduSuggestionsModel
import com.arcturus.browser.search.suggestions.DuckSuggestionsModel
import com.arcturus.browser.search.suggestions.GoogleSuggestionsModel
import com.arcturus.browser.search.suggestions.NaverSuggestionsModel
import com.arcturus.browser.search.suggestions.NoOpSuggestionsRepository
import com.arcturus.browser.search.suggestions.RequestFactory
import com.arcturus.browser.search.suggestions.SuggestionsRepository
import android.app.Application
import dagger.Reusable
import io.reactivex.rxjava3.core.Single
import okhttp3.OkHttpClient
import javax.inject.Inject
import kotlin.reflect.KClass

/**
 * The model that provides the search engine based
 * on the user's preference.
 */
@Reusable
class SearchEngineProvider @Inject constructor(
    private val userPreferences: UserPreferences,
    @SuggestionsClient private val okHttpClient: Single<OkHttpClient>,
    private val requestFactory: RequestFactory,
    private val application: Application,
    private val logger: Logger
) {

    private val searchEngines: List<Pair<KClass<out BaseSearchEngine>, () -> BaseSearchEngine>> = listOf(
        CustomSearch::class to { CustomSearch(userPreferences.searchUrl) },
        GoogleSearch::class to ::GoogleSearch,
        AskSearch::class to ::AskSearch,
        BingSearch::class to ::BingSearch,
        YahooSearch::class to ::YahooSearch,
        StartPageSearch::class to ::StartPageSearch,
        StartPageMobileSearch::class to ::StartPageMobileSearch,
        DuckSearch::class to ::DuckSearch,
        DuckLiteSearch::class to ::DuckLiteSearch,
        BaiduSearch::class to ::BaiduSearch,
        YandexSearch::class to ::YandexSearch,
        NaverSearch::class to ::NaverSearch
    )

    /**
     * Provide the [SuggestionsRepository] that maps to the user's current preference.
     */
    fun provideSearchSuggestions(): SuggestionsRepository =
        when (userPreferences.searchSuggestionChoice) {
            0 -> NoOpSuggestionsRepository()
            1 -> GoogleSuggestionsModel(okHttpClient, requestFactory, application, logger)
            3 -> BaiduSuggestionsModel(okHttpClient, requestFactory, application, logger)
            4 -> NaverSuggestionsModel(okHttpClient, requestFactory, application, logger)
            else -> DuckSuggestionsModel(okHttpClient, requestFactory, application, logger)
        }

    /**
     * Provide the [BaseSearchEngine] that maps to the user's current preference.
     */
    fun provideSearchEngine(): BaseSearchEngine =
        (searchEngines.getOrNull(userPreferences.searchChoice) ?: searchEngines[DEFAULT_SEARCH_ENGINE_INDEX])
            .second()

    /**
     * Return the serializable index of of the provided [BaseSearchEngine].
     */
    fun mapSearchEngineToPreferenceIndex(searchEngine: BaseSearchEngine): Int =
        searchEngines.indexOfFirst { (engineClass, _) -> engineClass.isInstance(searchEngine) }
            .takeIf { it >= 0 }
            ?: throw UnsupportedOperationException("Unknown search engine provided: " + searchEngine.javaClass)

    /**
     * Provide a list of all supported search engines.
     */
    fun provideAllSearchEngines(): List<BaseSearchEngine> =
        searchEngines.map { (_, createEngine) -> createEngine() }

    companion object {
        /** The persisted search-engine index used when no choice has been made. */
        const val DEFAULT_SEARCH_ENGINE_INDEX = 7
    }

}
