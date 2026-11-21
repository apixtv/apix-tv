package com.apix.app.ui.Home.Movies.engine

import android.content.Context
import android.util.Log
import com.apix.app.ui.Home.Movies.data.ApixItem
import com.apix.app.ui.Home.Movies.data.ExtractorLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.jsoup.Jsoup
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

/**
 * APiX-native declarative extraction engine.
 *
 * V1 JSON remains supported. V2 adds variables, typed HTTP requests, form/JSON bodies, JSONPath,
 * foreach loops, nested workflows, structured diagnostics and a reusable host-extractor registry.
 * No remote code, plugin bytecode, arbitrary JS or downloaded Kotlin is executed.
 */
class UniversalExtractor(private val context: Context) {

    /** Backwards-compatible entry point used by ApixRepository. */
    suspend fun resolve(
        providers: List<ProviderRule>,
        item: ApixItem,
        season: Int?,
        episode: Int?,
        emit: (ExtractorLink) -> Unit,
        progress: (String) -> Unit,
    ) {
        resolveDetailed(providers, item, season, episode, emit, progress)
    }

    /** Returns one report for each enabled provider; progress remains compatible with old UI. */
    suspend fun resolveDetailed(
        providers: List<ProviderRule>,
        item: ApixItem,
        season: Int?,
        episode: Int?,
        emit: (ExtractorLink) -> Unit,
        progress: (String) -> Unit = {},
    ): List<ProviderRunReport> = coroutineScope {
        val contentKind = when (item.kind) {
            com.apix.app.ui.Home.Movies.data.ApixKind.MOVIE -> "movie"
            com.apix.app.ui.Home.Movies.data.ApixKind.SERIES -> "series"
            com.apix.app.ui.Home.Movies.data.ApixKind.ANIME -> "anime"
        }
        val enabled = providers.filter { it.enabled && (it.mediaTypes.isEmpty() || contentKind in it.mediaTypes.map { kind -> kind.lowercase() }) }
            .take(ProviderRuleValidator.MAX_PROVIDERS)
        if (enabled.isEmpty()) return@coroutineScope emptyList()
        val emittedUrls = ConcurrentHashMap.newKeySet<String>()
        val next = AtomicInteger(0)
        val reports = arrayOfNulls<ProviderRunReport>(enabled.size)
        val workers = minOf(MAX_PARALLEL_PROVIDERS, enabled.size)
        List(workers) {
            launch(Dispatchers.IO) {
                while (true) {
                    coroutineContext.ensureActive()
                    val index = next.getAndIncrement()
                    if (index >= enabled.size) break
                    val provider = enabled[index]
                    val report = runProvider(provider, item, season, episode, emittedUrls, emit) { stage ->
                        progress("${provider.name.ifBlank { provider.id }}: $stage")
                    }
                    reports[index] = report
                    progress("${index + 1}/${enabled.size} مصدر")
                }
            }
        }.forEach { it.join() }
        reports.filterNotNull()
    }

    private suspend fun runProvider(
        provider: ProviderRule,
        item: ApixItem,
        season: Int?,
        episode: Int?,
        emittedUrls: MutableSet<String>,
        emit: (ExtractorLink) -> Unit,
        stage: (String) -> Unit,
    ): ProviderRunReport {
        val started = System.currentTimeMillis()
        val providerUrls = ConcurrentHashMap.newKeySet<String>()
        val safeEmit: (ExtractorLink) -> Unit = { link ->
            providerUrls.add(link.url)
            if (emittedUrls.add(link.url)) emit(link)
        }
        val pipeline = provider.workflow.ifEmpty { provider.steps }
        val validationErrors = ProviderRuleValidator.validate(provider)
        if (validationErrors.isNotEmpty()) {
            val error = validationErrors.joinToString("; ")
            ProviderDiagnostics.event(provider, "validate", "failed", error)
            return ProviderRunReport(provider.id, provider.name, ProviderRunReport.Status.FAILED, 0, 0,
                System.currentTimeMillis() - started, error)
        }

        val budget = ProviderBudget()
        val session = ProviderHttpSession(budget, context)
        return try {
            withTimeout(provider.timeoutMs.coerceIn(5_000L, 120_000L)) {
                val registry = HostExtractorRegistry(session)
                val scope = RuleScope(item, season, episode)
                val firstUrl = scope.resolve(provider.url)
                require(RuleTransforms.httpUrl(firstUrl, firstUrl) != null) { "Invalid provider URL" }
                val firstType = pipeline.firstOrNull()?.type?.lowercase().orEmpty()
                var values = listOf(ExtractorValue("", firstUrl, provider.headers))

                // V1 behaviour: fetch the search page before html/regex/direct steps. V2 request,
                // REST and browser steps control their own first request.
                if (firstType !in setOf("request", "http", "rest", "webview", "cloudflare") && !isDirectMediaUrl(firstUrl)) {
                    stage("request search")
                    val response = session.request(firstUrl, "GET", provider.headers, timeoutMs = 25_000)
                    values = listOf(ExtractorValue(response.body, response.finalUrl, provider.headers, response.contentType))
                    saveResponseVariables(scope, response)
                    ProviderDiagnostics.event(provider, "initial_request", "success", "http=${response.statusCode}; bytes=${response.body.length}")
                }

                if (pipeline.isNotEmpty()) {
                    values = runSteps(
                        pipeline, values, provider, scope, session, budget, registry, safeEmit,
                        stage, 0, provider.maxResults.coerceIn(1, ProviderRuleValidator.MAX_RESULTS),
                    )
                }

                stage("resolve media")
                val localSeen = linkedSetOf<String>()
                values.asSequence()
                    .filterNot { it.variableValue is Map<*, *> || it.variableValue is List<*> }
                    .take(provider.maxResults.coerceIn(1, ProviderRuleValidator.MAX_RESULTS))
                    .forEach { value ->
                        coroutineContext.ensureActive()
                        registry.resolve(value, provider, pipeline.lastOrNull()?.quality ?: 0, safeEmit, seen = localSeen)
                    }

                val emitted = providerUrls.size
                val status = if (emitted > 0) ProviderRunReport.Status.SUCCESS else ProviderRunReport.Status.FAILED
                ProviderDiagnostics.event(provider, "complete", status.name.lowercase(), "new_links=$emitted")
                ProviderRunReport(provider.id, provider.name, status,
                    budget.stepCount(), emitted, System.currentTimeMillis() - started,
                    if (emitted == 0) "No playable media URL found" else "")
            }
        } catch (cancelled: CancellationException) {
            if (cancelled is TimeoutCancellationException) {
                ProviderDiagnostics.failure(provider, cancelled)
                ProviderRunReport(provider.id, provider.name,
                    if (providerUrls.isNotEmpty()) ProviderRunReport.Status.PARTIAL else ProviderRunReport.Status.FAILED,
                    budget.stepCount(), providerUrls.size, System.currentTimeMillis() - started,
                    "Provider timed out")
            } else throw cancelled
        } catch (error: Exception) {
            ProviderDiagnostics.failure(provider, error)
            ProviderRunReport(provider.id, provider.name,
                if (providerUrls.isNotEmpty()) ProviderRunReport.Status.PARTIAL else ProviderRunReport.Status.FAILED,
                budget.stepCount(), providerUrls.size, System.currentTimeMillis() - started,
                ProviderDiagnostics.redact(error.message.orEmpty()).take(220))
        } finally {
            session.close()
        }
    }

    private suspend fun runSteps(
        steps: List<ExtractionStep>,
        inputValues: List<ExtractorValue>,
        provider: ProviderRule,
        scope: RuleScope,
        session: ProviderHttpSession,
        budget: ProviderBudget,
        registry: HostExtractorRegistry,
        emit: (ExtractorLink) -> Unit,
        stage: (String) -> Unit,
        depth: Int,
        maxResults: Int,
    ): List<ExtractorValue> {
        require(depth <= ProviderRuleValidator.MAX_LOOP_DEPTH) { "Workflow nesting is too deep" }
        var values = inputValues.take(maxResults)
        for ((stepIndex, step) in steps.withIndex()) {
            coroutineContext.ensureActive()
            val type = step.type.lowercase()
            val stepName = step.id.ifBlank { "${stepIndex + 1}:$type" }
            budget.consumeStep()
            val stepStarted = System.currentTimeMillis()
            stage(stepName)
            val output = mutableListOf<ExtractorValue>()
            val limit = step.maxResults.coerceIn(1, maxResults)

            try {
                when (type) {
                "set", "variable" -> {
                    val expression = step.body.ifBlank { step.url }
                    val resolved = scope.resolveValue(expression)
                    scope.save(step.save, resolved)
                    output += values
                }

                "request", "http" -> {
                    for (value in values) {
                        val address = requestAddress(step, value, scope)
                        val headers = expandedHeaders(value.headers + step.headers, scope)
                        val referer = value.pageUrl.takeIf { it.isNotBlank() && it != address }
                        val finalHeaders = if (referer != null && headers.keys.none { it.equals("Referer", true) })
                            headers + ("Referer" to referer) else headers
                        val body = scope.resolve(step.body)
                        val form = step.form.mapValues { scope.resolve(it.value) }
                        val query = step.query.mapValues { scope.resolve(it.value) }
                        val response = session.request(
                            address, step.method, finalHeaders, body, step.bodyType, scope.resolve(step.contentType),
                            query, form, step.timeoutMs,
                        )
                        saveResponseVariables(scope, response)
                        output += ExtractorValue(response.body, response.finalUrl, finalHeaders, response.contentType)
                    }
                }

                "html", "css" -> {
                    for (value in values) {
                        if (step.selector.isBlank()) throw IllegalArgumentException("HTML step requires selector")
                        val doc = Jsoup.parse(value.text, value.pageUrl)
                        doc.select(step.selector).take(limit).forEach { element ->
                            val rawAttribute = step.attribute.removePrefix("abs:")
                            val raw = when (rawAttribute.lowercase()) {
                                "text" -> element.text()
                                "html" -> element.html()
                                "outerhtml" -> element.outerHtml()
                                else -> element.attr(rawAttribute)
                            }.trim()
                            if (raw.isBlank()) return@forEach
                            val shouldResolve = step.absolute || step.attribute.startsWith("abs:") ||
                                rawAttribute.equals("href", true) || rawAttribute.equals("src", true) ||
                                rawAttribute.startsWith("data-", true) || looksLikeUrl(raw)
                            val resolved = if (shouldResolve) RuleTransforms.httpUrl(value.pageUrl, raw) else null
                            output += ExtractorValue(
                                text = if (step.absolute && resolved != null) resolved else raw,
                                pageUrl = value.pageUrl,
                                headers = value.headers + expandedHeaders(step.headers, scope),
                                contentType = "text/plain",
                                candidateUrl = resolved,
                            )
                        }
                    }
                }

                "regex" -> {
                    require(step.pattern.isNotBlank() && step.pattern.length <= 4_000) { "Invalid regex pattern" }
                    val regex = Regex(step.pattern)
                    for (value in values) {
                        regex.findAll(value.text.take(1_500_000)).take(limit).forEach { match ->
                            val raw = match.groupValues.getOrNull(step.group)?.trim().orEmpty()
                            if (raw.isNotBlank()) {
                                val candidate = RuleTransforms.httpUrl(value.pageUrl, raw)
                                    ?.takeIf { looksLikeUrl(raw) }
                                output += value.copy(text = raw, candidateUrl = candidate)
                            }
                        }
                    }
                }

                "json", "jsonpath", "rest" -> {
                    for (value in values) {
                        val source = if (type == "rest" || step.url.isNotBlank()) {
                            val address = requestAddress(step, value, scope)
                            val headers = expandedHeaders(value.headers + step.headers, scope)
                            val response = session.request(
                                address, step.method, headers, scope.resolve(step.body), step.bodyType,
                                scope.resolve(step.contentType), step.query.mapValues { scope.resolve(it.value) },
                                step.form.mapValues { scope.resolve(it.value) }, step.timeoutMs,
                            )
                            saveResponseVariables(scope, response)
                            ExtractorValue(response.body, response.finalUrl, headers, response.contentType)
                        } else value
                        JsonPathReader.readValues(source.text, step.path).take(limit).forEach { rawValue ->
                            val raw = when (rawValue) {
                                is Map<*, *>, is List<*> -> RuleScope.stringifyValue(rawValue)
                                else -> rawValue?.toString().orEmpty()
                            }
                            val candidate = RuleTransforms.httpUrl(source.pageUrl, raw)?.takeIf { looksLikeUrl(raw) }
                            output += ExtractorValue(
                                text = raw,
                                pageUrl = source.pageUrl,
                                headers = source.headers + expandedHeaders(step.headers, scope),
                                contentType = "text/plain",
                                candidateUrl = candidate,
                                variableValue = rawValue,
                            )
                        }
                    }
                }

                "decode" -> values.forEach { value ->
                    val decoded = RuleTransforms.decode(value.text, step.decoder, step.decoderOptions)
                    val candidate = RuleTransforms.httpUrl(value.pageUrl, decoded)?.takeIf { looksLikeUrl(decoded) }
                    output += value.copy(text = decoded, candidateUrl = candidate)
                }

                "unpack" -> values.forEach { value ->
                    val unpacked = RuleTransforms.unpack(value.text)
                    output += value.copy(text = unpacked,
                        candidateUrl = RuleTransforms.httpUrl(value.pageUrl, unpacked)?.takeIf { looksLikeUrl(unpacked) })
                }

                "follow" -> {
                    for (value in values) {
                        val target = candidateOf(value) ?: continue
                        val headers = if (value.headers.keys.any { it.equals("Referer", true) }) value.headers
                            else value.headers + ("Referer" to value.pageUrl)
                        val response = session.request(target, "GET", headers, timeoutMs = step.timeoutMs)
                        output += ExtractorValue(response.body, response.finalUrl, headers, response.contentType)
                    }
                }

                "foreach", "for_each", "loop" -> {
                    val itemsValue = if (step.items.isBlank()) values.map { it.candidateUrl ?: it.text }
                        else scope.resolveValue(step.items)
                    val items = when (itemsValue) {
                        is Iterable<*> -> itemsValue.toList()
                        is Array<*> -> itemsValue.toList()
                        null -> emptyList()
                        else -> listOf(itemsValue)
                    }.take(limit)
                    val alias = step.itemAlias.ifBlank { "item" }
                    for ((itemIndex, itemValue) in items.withIndex()) {
                        val oldItem = scope.values[alias]
                        val oldDefault = scope.values["item"]
                        val oldIndex = scope.values["index"]
                        scope.values[alias] = itemValue
                        scope.values["item"] = itemValue
                        scope.values["index"] = itemIndex
                        val raw = when (itemValue) {
                            is Map<*, *>, is List<*> -> itemValue.toString()
                            null -> ""
                            else -> itemValue.toString()
                        }
                        val nestedInput = values.firstOrNull()?.let { base ->
                            base.copy(
                                text = raw,
                                candidateUrl = RuleTransforms.httpUrl(base.pageUrl, raw)?.takeIf { looksLikeUrl(raw) },
                                variableValue = itemValue,
                            )
                        } ?: ExtractorValue(raw, provider.url, provider.headers, variableValue = itemValue)
                        if (step.steps.isNotEmpty()) {
                            output += runSteps(step.steps, listOf(nestedInput), provider, scope, session, budget,
                                registry, emit, stage, depth + 1, limit)
                        } else output += nestedInput
                        if (oldItem == null) scope.values.remove(alias) else scope.values[alias] = oldItem
                        if (oldDefault == null) scope.values.remove("item") else scope.values["item"] = oldDefault
                        if (oldIndex == null) scope.values.remove("index") else scope.values["index"] = oldIndex
                    }
                }

                "filter" -> {
                    output += values.filter { value -> evaluateFilter(value, step, scope) }
                }

                "direct", "emit", "host_extractor" -> {
                    for (value in values) {
                        registry.resolve(value, provider, step.quality, emit, seen = linkedSetOf())
                        output += value
                    }
                }

                "webview", "cloudflare" -> {
                    for (value in values) {
                        val address = step.url.takeIf { it.isNotBlank() }?.let(scope::resolve)
                            ?: candidateOf(value) ?: value.pageUrl
                        val headers = expandedHeaders(value.headers + step.headers, scope).toMutableMap()
                        if (headers.keys.none { it.equals("Cookie", true) }) {
                            val cookieHeader = session.cookieHeader(address)
                            if (cookieHeader.isNotBlank()) headers["Cookie"] = cookieHeader
                        }
                        budget.consumeRequest()
                        val browser = BrowserSession.load(context, address, headers)
                            ?: throw IllegalStateException("WebView did not return a page; interactive challenges are not bypassed")
                        browser.headers.entries.firstOrNull { it.key.equals("Cookie", true) }?.value
                            ?.let { session.importCookieHeader(address, it) }
                        output += ExtractorValue(browser.html, address, browser.headers, "text/html")
                        browser.videos.forEach { media ->
                            val candidate = RuleTransforms.httpUrl(address, media) ?: return@forEach
                            registry.resolve(ExtractorValue(candidate, address, browser.headers, candidateUrl = candidate),
                                provider, step.quality, emit, seen = linkedSetOf())
                        }
                    }
                }

                "drm_info", "drm_detect" -> {
                    // Detection-only: this engine does not recover or expose DRM content keys.
                    values.forEach { value ->
                        val info = DrmProtectionInspector.inspect(value.text)
                        ProviderDiagnostics.event(provider, stepName, "drm_info", info)
                        output += value
                    }
                }

                else -> throw IllegalArgumentException("Unsupported extraction step: ${step.type}")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ProviderDiagnostics.event(provider, stepName, "failed", error.javaClass.simpleName + ": " + error.message.orEmpty())
                throw error
            }

            var bounded = output.take(limit)
            if (step.follow && type !in setOf("follow", "foreach", "for_each", "loop")) {
                val followed = mutableListOf<ExtractorValue>()
                for (value in bounded) {
                    val target = candidateOf(value) ?: continue
                    val headers = if (value.headers.keys.any { it.equals("Referer", true) }) value.headers
                        else value.headers + ("Referer" to value.pageUrl)
                    val response = session.request(target, "GET", headers, timeoutMs = step.timeoutMs)
                    followed += ExtractorValue(response.body, response.finalUrl, headers, response.contentType)
                }
                if (followed.isNotEmpty()) bounded = followed
            }
            if (step.save.isNotBlank()) {
                val saved: List<Any?> = bounded.map { it.variableValue ?: it.candidateUrl ?: it.text }.filter { it != "" }
                scope.save(step.save, if (step.multiple || saved.size > 1) saved else saved.firstOrNull())
            }
            values = bounded
            ProviderDiagnostics.event(provider, stepName, "success",
                "count=${values.size}; elapsed_ms=${System.currentTimeMillis() - stepStarted}")
            if (values.isEmpty()) break
        }
        return values.take(maxResults)
    }

    private fun saveResponseVariables(scope: RuleScope, response: ProviderHttpResult) {
        val normalizedHeaders = response.headers.entries.associate { (key, value) -> key.lowercase() to value }
        scope.save("response", mapOf(
            "status" to response.statusCode,
            "statusCode" to response.statusCode,
            "url" to response.finalUrl,
            "finalUrl" to response.finalUrl,
            "contentType" to response.contentType,
            "headers" to normalizedHeaders,
        ))
        scope.save("responseStatus", response.statusCode)
        scope.save("responseUrl", response.finalUrl)
        scope.save("responseHeaders", normalizedHeaders)
    }

    private fun requestAddress(step: ExtractionStep, value: ExtractorValue, scope: RuleScope): String {
        val raw = step.url.takeIf { it.isNotBlank() }?.let(scope::resolve)
            ?: candidateOf(value) ?: value.pageUrl
        return RuleTransforms.httpUrl(value.pageUrl.ifBlank { raw }, raw)
            ?: throw IllegalArgumentException("Step URL is not a valid HTTP(S) URL")
    }

    private fun expandedHeaders(headers: Map<String, String>, scope: RuleScope): Map<String, String> =
        headers.mapValues { (_, value) -> scope.resolve(value) }.filterKeys { it.isNotBlank() }

    private fun candidateOf(value: ExtractorValue): String? = value.candidateUrl
        ?: RuleTransforms.httpUrl(value.pageUrl, value.text)?.takeIf { looksLikeUrl(value.text) }

    private fun looksLikeUrl(value: String): Boolean {
        val candidate = value.trim()
        if (candidate.isEmpty() || candidate.any(Char::isWhitespace)) return false
        if (candidate.startsWith("http://", true) || candidate.startsWith("https://", true) || candidate.startsWith("//")) return true
        if (candidate.startsWith("/") || candidate.startsWith("./") || candidate.startsWith("../")) return true
        return '/' in candidate && !candidate.contains(':')
    }

    private fun isDirectMediaUrl(value: String): Boolean = Regex("(?i)\\.(m3u8|mpd|mp4|m4v|mkv|webm|mov)(?:[?#&]|$)|/playlist/").containsMatchIn(value)

    private fun evaluateFilter(value: ExtractorValue, step: ExtractionStep, scope: RuleScope): Boolean {
        val expected = scope.resolve(step.expected)
        val actual = value.text
        val result = when (step.operator.lowercase()) {
            "equals", "eq" -> actual.equals(expected, true)
            "contains" -> actual.contains(expected, true)
            "starts_with" -> actual.startsWith(expected, true)
            "ends_with" -> actual.endsWith(expected, true)
            "regex", "matches" -> runCatching { Regex(expected).containsMatchIn(actual.take(200_000)) }.getOrDefault(false)
            "not_empty", "exists" -> actual.isNotBlank()
            else -> throw IllegalArgumentException("Unknown filter operator: ${step.operator}")
        }
        return if (step.negate) !result else result
    }

    companion object {
        private const val MAX_PARALLEL_PROVIDERS = 3
    }
}
