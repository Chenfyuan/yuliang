package app.yuliang

import app.yuliang.model.Provider
import app.yuliang.model.Reading
import app.yuliang.model.Source
import app.yuliang.model.WindowKind
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

val NOW: Instant = Instant.parse("2027-01-15T06:20:00Z")

fun reading(provider: Provider, window: WindowKind, used: Double, ago: Duration = 0.minutes, resetsIn: Duration? = null) =
    Reading(provider, window, NOW - ago, Source.SAMPLE, usedPercent = used, resetsAt = resetsIn?.let { NOW + it })
