package com.example.onread.data

/**
 * REPLY STYLES (setting presets)
 *
 * A reply style is a ready-made combination of the app's default settings.
 * Picking one changes only the DEFAULTS in Settings. A person's or group's
 * own reminder settings are not changed.
 *
 * To add, remove or tweak a style, edit the list in [ReplyStyles] below.
 * All numbers must be values the Settings sliders can show:
 *   - delay: 1, 5, 10-60 (every 5), 90-720 (every 30), 780-1440 (every 60) minutes
 *   - snooze: 1, 5, 10-60 (every 5), 90-240 (every 30) minutes
 *   - max snoozes: 1-5
 */
data class ReplyStyle(
    val id: String,
    val name: String,
    val description: String,
    val example: String,
    val delayMinutes: Int = 60,
    val useSpecificTime: Boolean = false,
    val specificHour: Int = 20,
    val specificMinute: Int = 0,
    val snoozeEnabled: Boolean,
    val snoozeDurationMinutes: Int = 15,
    val maxSnoozeCount: Int = 3,
    val savedContactsOnly: Boolean
) {
    /** True if the current settings are exactly this style. */
    fun matches(current: ReplySettings): Boolean {
        if (current.useSpecificTime != useSpecificTime) return false
        if (useSpecificTime) {
            if (current.specificHour != specificHour || current.specificMinute != specificMinute) return false
        } else {
            if (current.delayMinutes != delayMinutes) return false
        }
        if (current.snoozeEnabled != snoozeEnabled) return false
        if (snoozeEnabled) {
            if (current.snoozeDurationMinutes != snoozeDurationMinutes) return false
            if (current.maxSnoozeCount != maxSnoozeCount) return false
        }
        return current.savedContactsOnly == savedContactsOnly
    }
}

/** The settings a reply style controls, as they are right now. */
data class ReplySettings(
    val delayMinutes: Int,
    val useSpecificTime: Boolean,
    val specificHour: Int,
    val specificMinute: Int,
    val snoozeEnabled: Boolean,
    val snoozeDurationMinutes: Int,
    val maxSnoozeCount: Int,
    val savedContactsOnly: Boolean
)

object ReplyStyles {

    val QUICK_REPLIER = ReplyStyle(
        id = "quick_replier",
        name = "Quick replier",
        description = "For when you like to answer fast.",
        example = "If Ana texts you at 3:00 PM, Onread reminds you at 3:15 PM.",
        delayMinutes = 15,
        snoozeEnabled = true,
        snoozeDurationMinutes = 10,
        maxSnoozeCount = 2,
        savedContactsOnly = false
    )

    val GENTLE_NUDGE = ReplyStyle(
        id = "gentle_nudge",
        name = "Gentle nudge",
        description = "A relaxed reminder that works for most people.",
        example = "If Ana texts you at 3:00 PM, Onread reminds you at 5:00 PM.",
        delayMinutes = 120,
        snoozeEnabled = true,
        snoozeDurationMinutes = 60,
        maxSnoozeCount = 3,
        savedContactsOnly = true
    )

    val END_OF_DAY = ReplyStyle(
        id = "end_of_day",
        name = "End-of-day catch-up",
        description = "For busy days. Catch up on everyone at once.",
        example = "If Ana texts you at 3:00 PM, Onread reminds you at 8:00 PM.",
        useSpecificTime = true,
        specificHour = 20,
        specificMinute = 0,
        snoozeEnabled = true,
        snoozeDurationMinutes = 30,
        maxSnoozeCount = 2,
        savedContactsOnly = false
    )

    val ONLY_MY_PEOPLE = ReplyStyle(
        id = "only_my_people",
        name = "Only my people",
        description = "For when you get lots of texts from unknown numbers.",
        example = "Saved contacts get a reminder after 1 hour. Unknown numbers are ignored.",
        delayMinutes = 60,
        snoozeEnabled = false,
        savedContactsOnly = true
    )

    /** The order the styles are shown in. */
    val all = listOf(QUICK_REPLIER, GENTLE_NUDGE, END_OF_DAY, ONLY_MY_PEOPLE)

    /** The style that is pre-selected in the tutorial. */
    val RECOMMENDED = GENTLE_NUDGE

    fun byId(id: String?): ReplyStyle? = all.firstOrNull { it.id == id }

    /** The style the current settings match exactly, or null if they're customized. */
    fun matching(current: ReplySettings): ReplyStyle? = all.firstOrNull { it.matches(current) }
}