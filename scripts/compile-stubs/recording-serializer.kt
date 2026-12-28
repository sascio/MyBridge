// Stands in for the compiler-generated serializer, for scripts/kotlin-test.sh only.
//
// The serialization plugin cannot be loaded in this sandbox, so RecordingSchedule.serializer()
// has nothing to resolve to. Everyone here throws rather than pretending to encode: a test that
// relies on real JSON fails visibly instead of passing against a fake.
package com.nuvio.app.features.livetv.recording

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

private fun unavailable(): Nothing = throw UnsupportedOperationException("serialization plugin unavailable")

/** Stands in for `RecordingSchedule.serializer()`. */
fun recordingScheduleSerializer(): KSerializer<RecordingSchedule> = object : KSerializer<RecordingSchedule> {
    override val descriptor: SerialDescriptor get() = unavailable()
    override fun serialize(encoder: Encoder, value: RecordingSchedule) = unavailable()
    override fun deserialize(decoder: Decoder): RecordingSchedule = unavailable()
}

/** Stands in for `SeriesRule.serializer()`. */
fun seriesRuleSerializer(): KSerializer<SeriesRule> = object : KSerializer<SeriesRule> {
    override val descriptor: SerialDescriptor get() = unavailable()
    override fun serialize(encoder: Encoder, value: SeriesRule) = unavailable()
    override fun deserialize(decoder: Decoder): SeriesRule = unavailable()
}

/** Stands in for `RepeatRule.serializer()`. */
fun repeatRuleSerializer(): KSerializer<RepeatRule> = object : KSerializer<RepeatRule> {
    override val descriptor: SerialDescriptor get() = unavailable()
    override fun serialize(encoder: Encoder, value: RepeatRule) = unavailable()
    override fun deserialize(decoder: Decoder): RepeatRule = unavailable()
}
