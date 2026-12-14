// Stands in for the compiler-generated serializers, for scripts/kotlin-test.sh only.
//
// The serialization plugin cannot be loaded in this sandbox, so LiveTvSportsSettings.kt's four
// serializer() calls have nothing to resolve to. Every method throws: a test that round-trips JSON
// fails visibly here rather than passing against a fake.
package com.nuvio.app.features.livetv.sports

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

private fun unavailable(): Nothing = throw UnsupportedOperationException("serialization plugin unavailable")

class SettingsSerializer : KSerializer<LiveTvSportsSettings> {
    override val descriptor: SerialDescriptor get() = unavailable()
    override fun serialize(encoder: Encoder, value: LiveTvSportsSettings) = unavailable()
    override fun deserialize(decoder: Decoder): LiveTvSportsSettings = unavailable()
}

class FollowsSerializer : KSerializer<LiveTvSportsFollows> {
    override val descriptor: SerialDescriptor get() = unavailable()
    override fun serialize(encoder: Encoder, value: LiveTvSportsFollows) = unavailable()
    override fun deserialize(decoder: Decoder): LiveTvSportsFollows = unavailable()
}
