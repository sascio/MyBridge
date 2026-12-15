package com.nuvio.app.features.livetv.filter

/**
 * Reading and writing the viewer's own names, numbers, group names and logos.
 *
 * Kept out of the repository because it is the part with a format to get wrong, and
 * because a stored file is the one thing here that outlives a mistake: a decoder that
 * loses a rename does not fail loudly, it just quietly shows the provider's name again.
 * Pure functions over strings, so they are tested on both targets.
 *
 * `name`, `number`, `group`, `logo`, and `epg` share one blob, one entry per
 * line, fields separated by the same control characters the playlist blob uses. Separate
 * records rather than one record per channel, because a rename and a number are
 * independent: setting one must not overwrite the other.
 */
internal object ChannelDisplayOverridesCodec {
    private const val RECORD = "\u001E"
    private const val FIELD = "\u001F"

    fun encode(overrides: ChannelDisplayOverrides): String {
        val records = mutableListOf<String>()
        overrides.channelNames.forEach { (channelId, name) ->
            records += record("name", channelId, name)
        }
        overrides.channelNumbers.forEach { (channelId, number) ->
            records += record("number", channelId, number.toString())
        }
        overrides.groupNames.forEach { (groupId, name) ->
            records += record("group", groupId, name)
        }
        overrides.channelLogos.forEach { (channelId, logo) ->
            records += record("logo", channelId, logo)
        }
        overrides.channelEpgAssignments.forEach { (channelId, id) -> records += record("epg", channelId, id) }
        return records.joinToString(RECORD)
    }

    fun decode(blob: String): ChannelDisplayOverrides {
        if (blob.isBlank()) return ChannelDisplayOverrides()
        val channelNames = LinkedHashMap<String, String>()
        val channelNumbers = LinkedHashMap<String, Int>()
        val groupNames = LinkedHashMap<String, String>()
        val channelLogos = LinkedHashMap<String, String>()
        val channelEpgAssignments = LinkedHashMap<String, String>()
        blob.split(RECORD).forEach { line ->
            if (line.isBlank()) return@forEach
            val fields = line.split(FIELD).map(::unescape)
            val key = fields.getOrNull(1)?.takeIf(String::isNotBlank) ?: return@forEach
            val value = fields.getOrNull(2).orEmpty()
            when (fields.firstOrNull()) {
                "name" -> if (value.isNotBlank()) channelNames[key] = value
                "number" -> value.toIntOrNull()?.takeIf { it > 0 }?.let { channelNumbers[key] = it }
                "group" -> if (value.isNotBlank()) groupNames[key] = value
                "logo" -> if (value.isNotBlank()) channelLogos[key] = value
                "epg" -> if (value.isNotBlank()) channelEpgAssignments[key] = value
            }
        }
        return ChannelDisplayOverrides(
            channelNames = channelNames,
            channelNumbers = channelNumbers,
            groupNames = groupNames,
            channelLogos = channelLogos,
            channelEpgAssignments = channelEpgAssignments,
        )
    }

    /** How provider decoration is stripped; two fields, so it has its own pair of functions. */
    fun encodeCleaning(cleaning: ChannelNameCleaning): String =
        listOf(cleaning.removals, cleaning.cleanGroupNames.toString())
            .joinToString(FIELD, transform = ::escape)

    fun decodeCleaning(blob: String): ChannelNameCleaning {
        if (blob.isBlank()) return ChannelNameCleaning()
        val fields = blob.split(FIELD).map(::unescape)
        return ChannelNameCleaning(
            removals = fields.getOrNull(0).orEmpty(),
            cleanGroupNames = fields.getOrNull(1)?.toBooleanStrictOrNull() ?: false,
        )
    }

    private fun record(kind: String, key: String, value: String): String =
        listOf(kind, key, value).joinToString(FIELD, transform = ::escape)

    // The separator characters are what a channel name can never contain by accident, so
    // they are escaped rather than stripped: a group name with a percent sign is legal
    // text and has to come back exactly as typed.
    private fun escape(value: String): String =
        value
            .replace("%", "%25")
            .replace(RECORD, "%1E")
            .replace(FIELD, "%1F")

    private fun unescape(value: String): String =
        value
            .replace("%1F", FIELD)
            .replace("%1E", RECORD)
            .replace("%25", "%")
}
