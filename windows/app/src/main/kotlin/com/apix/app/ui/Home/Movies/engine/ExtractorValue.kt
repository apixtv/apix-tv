package com.apix.app.ui.Home.Movies.engine

/** A value moving through the extraction graph. candidateUrl and structured value stay distinct. */
internal data class ExtractorValue(
    val text: String,
    val pageUrl: String,
    val headers: Map<String, String> = emptyMap(),
    val contentType: String = "",
    val candidateUrl: String? = null,
    val variableValue: Any? = null,
)
