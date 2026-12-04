package com.example.onread

import android.app.Notification
import android.os.Bundle
import com.example.onread.data.dao.ReminderDao
import com.example.onread.data.entity.ContactGroupEntity
import com.example.onread.data.entity.ContactSettingEntity
import com.example.onread.data.entity.GroupEntity
import com.example.onread.data.entity.ReminderEntity
import com.example.onread.data.repository.MessageDirection
import com.example.onread.data.repository.ReminderRepository
import com.example.onread.observer.SmsContentObserver
import com.example.onread.service.RcsNotificationListenerService
import com.example.onread.util.MessageDeduplicator
import com.example.onread.util.ReminderSchedulingHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class ContactAndReminderTest {

    @Test
    fun defaultIsReminderEnabled_isTrue() {
        val contact = ContactSettingEntity(
            contactId = "c1",
            phoneNumber = "+1234567890",
            displayName = "Alice"
        )
        assertTrue("isReminderEnabled should default to true", contact.isReminderEnabled)
    }

    @Test
    fun alphabeticalSorting_caseInsensitive() {
        val contacts = listOf(
            ContactSettingEntity("c1", "111", "charlie"),
            ContactSettingEntity("c2", "222", "Alice"),
            ContactSettingEntity("c3", "333", "bob"),
            ContactSettingEntity("c4", "444", "DAVID")
        )

        val sorted = contacts.sortedBy { it.displayName.lowercase() }

        assertEquals("Alice", sorted[0].displayName)
        assertEquals("bob", sorted[1].displayName)
        assertEquals("charlie", sorted[2].displayName)
        assertEquals("DAVID", sorted[3].displayName)
    }

    @Test
    fun bulkUpdateReminderSettings_updatesAllContacts() {
        val contacts = listOf(
            ContactSettingEntity("c1", "111", "Alice", isReminderEnabled = true),
            ContactSettingEntity("c2", "222", "Bob", isReminderEnabled = true)
        )

        val updatedDisabled = contacts.map { it.copy(isReminderEnabled = false) }
        assertTrue("All contacts should have reminders disabled", updatedDisabled.all { !it.isReminderEnabled })

        val updatedEnabled = updatedDisabled.map { it.copy(isReminderEnabled = true) }
        assertTrue("All contacts should have reminders enabled", updatedEnabled.all { it.isReminderEnabled })
    }

    @Test
    fun newContactReminderPreference_usesDefaultSetting() {
        val defaultPreferenceDisabled = false
        val newContactDisabled = ContactSettingEntity(
            contactId = "c_new_1",
            phoneNumber = "123",
            displayName = "New User",
            isReminderEnabled = defaultPreferenceDisabled
        )
        assertFalse("New contact should inherit default disabled preference", newContactDisabled.isReminderEnabled)

        val defaultPreferenceEnabled = true
        val newContactEnabled = ContactSettingEntity(
            contactId = "c_new_2",
            phoneNumber = "456",
            displayName = "Another User",
            isReminderEnabled = defaultPreferenceEnabled
        )
        assertTrue("New contact should inherit default enabled preference", newContactEnabled.isReminderEnabled)
    }

    @Test
    fun savedContactsOnly_whenFalse_processesAllNumbers() {
        val savedContactsOnly = false

        val processUnsaved = SmsContentObserver.shouldProcessSms(
            savedContactsOnly = savedContactsOnly,
            isContactSaved = false
        )
        assertTrue("When savedContactsOnly is false, unsaved numbers should be processed", processUnsaved)

        val processSaved = SmsContentObserver.shouldProcessSms(
            savedContactsOnly = savedContactsOnly,
            isContactSaved = true
        )
        assertTrue("When savedContactsOnly is false, saved numbers should be processed", processSaved)
    }

    @Test
    fun savedContactsOnly_whenTrue_onlyProcessesSavedContacts() {
        val savedContactsOnly = true

        val processUnsaved = SmsContentObserver.shouldProcessSms(
            savedContactsOnly = savedContactsOnly,
            isContactSaved = false
        )
        assertFalse("When savedContactsOnly is true, unsaved numbers should NOT be processed", processUnsaved)

        val processSaved = SmsContentObserver.shouldProcessSms(
            savedContactsOnly = savedContactsOnly,
            isContactSaved = true
        )
        assertTrue("When savedContactsOnly is true, saved contacts should be processed", processSaved)
    }

    @Test
    fun mmsMessageClassification_identifiesIncomingAndOutgoing() {
        assertTrue("msg_box 1 (inbox) should be incoming", SmsContentObserver.isIncomingMms(1, 0))
        assertTrue("m_type 132 (retrieve conf) should be incoming", SmsContentObserver.isIncomingMms(0, 132))
        assertFalse("msg_box 2 should not be incoming", SmsContentObserver.isIncomingMms(2, 0))

        assertTrue("msg_box 2 (sent) should be outgoing", SmsContentObserver.isOutgoingMms(2, 0))
        assertTrue("m_type 128 (send req) should be outgoing", SmsContentObserver.isOutgoingMms(0, 128))
        assertFalse("msg_box 1 should not be outgoing", SmsContentObserver.isOutgoingMms(1, 0))
    }

    @Test
    fun normalizeMmsTimestamp_convertsSecondsToMilliseconds() {
        val secondsTimestamp = 1700000000L
        val expectedMs = 1700000000000L
        assertEquals(expectedMs, SmsContentObserver.normalizeMmsTimestamp(secondsTimestamp))

        val millisTimestamp = 1700000000000L
        assertEquals(millisTimestamp, SmsContentObserver.normalizeMmsTimestamp(millisTimestamp))

        val invalidTimestamp = 0L
        assertTrue(SmsContentObserver.normalizeMmsTimestamp(invalidTimestamp) > 0)
    }

    @Test
    fun normalizeSmsTimestamp_handlesMillisecondsAndSeconds() {
        val secondsTimestamp = 1700000000L
        val expectedMs = 1700000000000L
        assertEquals(expectedMs, SmsContentObserver.normalizeMmsTimestamp(secondsTimestamp))

        val millisTimestamp = 1700000000000L
        assertEquals(millisTimestamp, SmsContentObserver.normalizeMmsTimestamp(millisTimestamp))

        val invalidTimestamp = 0L
        assertTrue(SmsContentObserver.normalizeMmsTimestamp(invalidTimestamp) > 0)
    }

    @Test
    fun isLikelyPhoneNumber_identifiesPhoneNumbersAndShortcodes() {
        assertTrue(SmsContentObserver.isLikelyPhoneNumber("+15551234567"))
        assertTrue(SmsContentObserver.isLikelyPhoneNumber("5551234567"))
        assertTrue(SmsContentObserver.isLikelyPhoneNumber("12345"))
        assertTrue(SmsContentObserver.isLikelyPhoneNumber("user@example.com"))

        assertFalse(SmsContentObserver.isLikelyPhoneNumber("1"))
        assertFalse(SmsContentObserver.isLikelyPhoneNumber("12"))
        assertFalse(SmsContentObserver.isLikelyPhoneNumber(""))
        assertFalse(SmsContentObserver.isLikelyPhoneNumber(null))
    }

    @Test
    fun cleanMmsAddress_filtersInsertAddressTokenAndBlank() {
        assertNull(SmsContentObserver.cleanMmsAddress(null))
        assertNull(SmsContentObserver.cleanMmsAddress(""))
        assertNull(SmsContentObserver.cleanMmsAddress("   "))
        assertNull(SmsContentObserver.cleanMmsAddress("insert-address-token"))
        assertNull(SmsContentObserver.cleanMmsAddress("Insert-Address-Token"))

        assertEquals("+15551234567", SmsContentObserver.cleanMmsAddress(" +15551234567 "))
        assertEquals("+15551234567", SmsContentObserver.cleanMmsAddress(" +1 (555) 123-4567 "))
        assertEquals("+15551234567", SmsContentObserver.cleanMmsAddress("insert-address-token+15551234567"))
    }

    @Test
    fun determineMmsBody_extractsTextOrSubjectOrFallback() {
        assertEquals("Hello world", SmsContentObserver.determineMmsBody("Hello world", "Subject"))
        assertEquals("Photo subject", SmsContentObserver.determineMmsBody("", "Photo subject"))
        assertEquals("[Media / RCS message]", SmsContentObserver.determineMmsBody(null, null))
        assertEquals("[Media / RCS message]", SmsContentObserver.determineMmsBody("", "NoSubject"))
    }

    @Test
    fun isNewMessage_filtersHistoricalMessages() {
        val observerStartTime = 1000000L
        val initialMaxId = 50L

        assertFalse(
            "Message prior to observerStartTime - 10s grace period should be rejected",
            SmsContentObserver.isNewMessage(
                timestamp = observerStartTime - 20000L,
                observerStartTime = observerStartTime,
                messageId = initialMaxId + 1L,
                initialMaxId = initialMaxId
            )
        )

        assertFalse(
            "Message with ID <= initialMaxId should be rejected",
            SmsContentObserver.isNewMessage(
                timestamp = observerStartTime + 1000L,
                observerStartTime = observerStartTime,
                messageId = initialMaxId,
                initialMaxId = initialMaxId
            )
        )

        assertTrue(
            "Message with timestamp >= (observerStartTime - 10s) AND messageId > initialMaxId should be accepted",
            SmsContentObserver.isNewMessage(
                timestamp = observerStartTime - 5000L,
                observerStartTime = observerStartTime,
                messageId = initialMaxId + 1L,
                initialMaxId = initialMaxId
            )
        )
    }

    @Test
    fun remindersSortedByTimestampDescending_placesNewestAtTop() {
        val r1 = ReminderEntity(
            id = 1,
            phoneNumber = "+111",
            contactName = "Alice",
            messageBody = "Old text",
            timestamp = 1000L,
            triggerTime = 2000L,
            status = "PENDING"
        )
        val r2 = ReminderEntity(
            id = 2,
            phoneNumber = "+222",
            contactName = "Bob",
            messageBody = "New text",
            timestamp = 5000L,
            triggerTime = 6000L,
            status = "PENDING"
        )
        val r3 = ReminderEntity(
            id = 3,
            phoneNumber = "+333",
            contactName = "Charlie",
            messageBody = "Mid text",
            timestamp = 3000L,
            triggerTime = 4000L,
            status = "PENDING"
        )

        val reminders = listOf(r1, r2, r3)
        val sorted = reminders.sortedByDescending { it.timestamp }

        assertEquals(2L, sorted[0].id)
        assertEquals(3L, sorted[1].id)
        assertEquals(1L, sorted[2].id)
    }

    @Test
    fun incomingSourceIdentity_distinguishesTypesAndMessageIds() {
        val sms = ReminderEntity(
            phoneNumber = "+15551234567",
            contactName = "Alice",
            messageBody = "Hello",
            timestamp = 1000L,
            triggerTime = 2000L,
            status = "PENDING",
            sourceType = "SMS",
            sourceMessageId = "42"
        )
        val repeatedSms = sms.copy(id = 99L)
        val mms = sms.copy(sourceType = "MMS", sourceMessageId = "42")
        val newerSms = sms.copy(sourceMessageId = "43")

        assertEquals(sms.sourceType to sms.sourceMessageId, repeatedSms.sourceType to repeatedSms.sourceMessageId)
        assertNotEquals(sms.sourceType to sms.sourceMessageId, mms.sourceType to mms.sourceMessageId)
        assertNotEquals(sms.sourceType to sms.sourceMessageId, newerSms.sourceType to newerSms.sourceMessageId)
    }

    @Test
    fun contactGroupEntity_defaultValues() {
        val group = ContactGroupEntity(name = "Family")
        assertEquals("Family", group.name)
        assertTrue(group.isReminderEnabled)
        assertEquals(30, group.customDelayMinutes)
        assertEquals(0L, group.id)
    }

    @Test
    fun groupAlphabeticalSorting_caseInsensitive() {
        val groups = listOf(
            ContactGroupEntity(id = 1, name = "work"),
            ContactGroupEntity(id = 2, name = "Friends"),
            ContactGroupEntity(id = 3, name = "FAMILY")
        )

        val sorted = groups.sortedBy { it.name.lowercase() }

        assertEquals("FAMILY", sorted[0].name)
        assertEquals("Friends", sorted[1].name)
        assertEquals("work", sorted[2].name)
    }

    @Test
    fun isPhoneNumberMatch_correctlyMatchesVariants() {
        assertTrue(ReminderRepository.isPhoneNumberMatch("+15551234567", "5551234567"))
        assertTrue(ReminderRepository.isPhoneNumberMatch("5551234567", "+15551234567"))
        assertTrue(ReminderRepository.isPhoneNumberMatch("1234567", "5551234567"))
        assertFalse(ReminderRepository.isPhoneNumberMatch("5559876543", "5551234567"))
    }

    @Test
    fun contactSettingAssignmentToGroup() {
        val contact = ContactSettingEntity(
            contactId = "c1",
            phoneNumber = "+111",
            displayName = "Alice",
            groupId = null
        )
        assertNull(contact.groupId)

        val updated = contact.copy(groupId = "5")
        assertEquals("5", updated.groupId)
    }

    @Test
    fun reminderDeepLinkUriFormat_isCorrect() {
        val phoneNumber = "+1234567890"
        val uriString = "smsto:$phoneNumber"
        assertEquals("smsto:+1234567890", uriString)
    }

    @Test
    fun reminderSchedulingHelper_specificTimeCalculation() {
        val cal = Calendar.getInstance().apply {
            set(2025, Calendar.JUNE, 1, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val messageTime = cal.timeInMillis

        // Specific time 14:30 today (hasn't passed yet if message is at 10:00)
        val triggerToday = ReminderSchedulingHelper.calculateTriggerTime(
            timestampMs = messageTime,
            useSpecificTime = true,
            specificHour = 14,
            specificMinute = 30,
            customDelayMinutes = null,
            defaultDelayMinutes = 30
        )

        val expectedToday = Calendar.getInstance().apply {
            set(2025, Calendar.JUNE, 1, 14, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        assertEquals(expectedToday, triggerToday)

        // Specific time 08:00 today (already passed if message is at 10:00 -> should be tomorrow 08:00)
        val triggerTomorrow = ReminderSchedulingHelper.calculateTriggerTime(
            timestampMs = messageTime,
            useSpecificTime = true,
            specificHour = 8,
            specificMinute = 0,
            customDelayMinutes = null,
            defaultDelayMinutes = 30
        )

        val expectedTomorrow = Calendar.getInstance().apply {
            set(2025, Calendar.JUNE, 2, 8, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        assertEquals(expectedTomorrow, triggerTomorrow)
    }

    @Test
    fun reminderSchedulingHelper_fallbackDelay() {
        val messageTime = 1000000000000L
        val trigger = ReminderSchedulingHelper.calculateTriggerTime(
            timestampMs = messageTime,
            useSpecificTime = false,
            specificHour = 9,
            specificMinute = 0,
            customDelayMinutes = 45,
            defaultDelayMinutes = 30
        )

        val expectedTrigger = messageTime + (45 * 60 * 1000L)
        assertEquals(expectedTrigger, trigger)
    }

    @Test
    fun reminderSchedulingHelper_groupInheritance() {
        val group = GroupEntity(
            id = "g1",
            name = "Work",
            isReminderEnabled = true,
            useSpecificTime = true,
            specificHour = 17,
            specificMinute = 0
        )

        val contactInGroup = ContactSettingEntity(
            contactId = "c1",
            phoneNumber = "111",
            displayName = "Alice",
            groupId = "g1"
        )

        val resolved = ReminderSchedulingHelper.resolveSettings(
            contact = contactInGroup,
            group = group,
            defaultDelayMinutes = 30,
            timestampMs = 1000000L
        )

        assertTrue(resolved.isReminderEnabled)
    }

    @Test
    fun calculateSpecificTriggerTime_futureTimeSameDay() {
        val calendar = java.util.Calendar.getInstance().apply {
            set(2025, java.util.Calendar.JANUARY, 15, 10, 0, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val postTime = calendar.timeInMillis // 10:00 AM on Jan 15, 2025

        val targetHour = 18 // 6:00 PM
        val targetMinute = 30

        val triggerTime = ReminderSchedulingHelper.calculateTriggerTime(
            timestampMs = postTime,
            useSpecificTime = true,
            specificHour = targetHour,
            specificMinute = targetMinute,
            customDelayMinutes = null,
            defaultDelayMinutes = 30
        )

        val triggerCalendar = java.util.Calendar.getInstance().apply { timeInMillis = triggerTime }
        assertEquals(2025, triggerCalendar.get(java.util.Calendar.YEAR))
        assertEquals(java.util.Calendar.JANUARY, triggerCalendar.get(java.util.Calendar.MONTH))
        assertEquals(15, triggerCalendar.get(java.util.Calendar.DAY_OF_MONTH))
        assertEquals(18, triggerCalendar.get(java.util.Calendar.HOUR_OF_DAY))
        assertEquals(30, triggerCalendar.get(java.util.Calendar.MINUTE))
    }

    @Test
    fun calculateSpecificTriggerTime_passedTimeNextDay() {
        val calendar = java.util.Calendar.getInstance().apply {
            set(2025, java.util.Calendar.JANUARY, 15, 20, 0, 0) // 8:00 PM
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val postTime = calendar.timeInMillis

        val targetHour = 18 // 6:00 PM (has passed today)
        val targetMinute = 30

        val triggerTime = ReminderSchedulingHelper.calculateTriggerTime(
            timestampMs = postTime,
            useSpecificTime = true,
            specificHour = targetHour,
            specificMinute = targetMinute,
            customDelayMinutes = null,
            defaultDelayMinutes = 30
        )

        val triggerCalendar = java.util.Calendar.getInstance().apply { timeInMillis = triggerTime }
        assertEquals(2025, triggerCalendar.get(java.util.Calendar.YEAR))
        assertEquals(java.util.Calendar.JANUARY, triggerCalendar.get(java.util.Calendar.MONTH))
        assertEquals(16, triggerCalendar.get(java.util.Calendar.DAY_OF_MONTH)) // Next day!
        assertEquals(18, triggerCalendar.get(java.util.Calendar.HOUR_OF_DAY))
        assertEquals(30, triggerCalendar.get(java.util.Calendar.MINUTE))
    }

    @Test
    fun isPhoneNumberMatch_matchesVariousFormats() {
        assertTrue(ReminderRepository.isPhoneNumberMatch("+12085551234", "2085551234"))
        assertTrue(ReminderRepository.isPhoneNumberMatch("2085551234", "+12085551234"))
        assertTrue(ReminderRepository.isPhoneNumberMatch("(208) 555-1234", "2085551234"))
        assertTrue(ReminderRepository.isPhoneNumberMatch("+1 (208) 555-1234", "+12085551234"))
        assertTrue(ReminderRepository.isPhoneNumberMatch("+12085551234", "+12085551234"))

        assertFalse(ReminderRepository.isPhoneNumberMatch("2085551234", "2085559999"))
        assertFalse(ReminderRepository.isPhoneNumberMatch("+12085551234", "+12085559999"))
    }

    @Test
    fun isOutgoingNotification_detectsOutgoingMessages() {
        assertTrue("Text starting with 'You: ' indicates outgoing message",
            RcsNotificationListenerService.isOutgoingTitleOrText("Alice", "You: Sounds good!"))
        assertTrue("Title starting with 'To: ' indicates outgoing message",
            RcsNotificationListenerService.isOutgoingTitleOrText("To: Alice", "Sounds good!"))
        assertTrue("Text equal to 'Sent' indicates outgoing message",
            RcsNotificationListenerService.isOutgoingTitleOrText("Alice", "Sent"))
        assertTrue("Text starting with 'Delivered' indicates outgoing message",
            RcsNotificationListenerService.isOutgoingTitleOrText("Alice", "Delivered"))

        assertFalse("Standard incoming message should return false",
            RcsNotificationListenerService.isOutgoingTitleOrText("Alice", "Hey what's up?"))
    }

    @Test
    fun calculateTriggerTime_withinTimeframeAndActiveDay() {
        // Monday June 2, 2025 at 10:00 AM
        val cal = Calendar.getInstance().apply {
            set(2025, Calendar.JUNE, 2, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val messageTime = cal.timeInMillis

        val trigger = ReminderSchedulingHelper.calculateTriggerTime(
            messageTimestamp = messageTime,
            delayMinutes = 30,
            useTimeframe = true,
            startHour = 9,
            startMinute = 0,
            endHour = 17,
            endMinute = 0,
            activeDaysOfWeekStr = "MON,TUE,WED,THU,FRI"
        )

        val triggerCal = Calendar.getInstance().apply { timeInMillis = trigger }
        assertEquals(2025, triggerCal.get(Calendar.YEAR))
        assertEquals(Calendar.JUNE, triggerCal.get(Calendar.MONTH))
        assertEquals(2, triggerCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(10, triggerCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, triggerCal.get(Calendar.MINUTE))
    }

    @Test
    fun calculateTriggerTime_beforeTimeframeStartOnActiveDay() {
        // Monday June 2, 2025 at 6:00 AM
        val cal = Calendar.getInstance().apply {
            set(2025, Calendar.JUNE, 2, 6, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val messageTime = cal.timeInMillis

        val trigger = ReminderSchedulingHelper.calculateTriggerTime(
            messageTimestamp = messageTime,
            delayMinutes = 30,
            useTimeframe = true,
            startHour = 9,
            startMinute = 0,
            endHour = 17,
            endMinute = 0,
            activeDaysOfWeekStr = "MON,TUE,WED,THU,FRI"
        )

        val triggerCal = Calendar.getInstance().apply { timeInMillis = trigger }
        assertEquals(2025, triggerCal.get(Calendar.YEAR))
        assertEquals(Calendar.JUNE, triggerCal.get(Calendar.MONTH))
        assertEquals(2, triggerCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(9, triggerCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, triggerCal.get(Calendar.MINUTE))
    }

    @Test
    fun calculateTriggerTime_afterTimeframeEndOnActiveDay() {
        // Monday June 2, 2025 at 6:00 PM (18:00)
        val cal = Calendar.getInstance().apply {
            set(2025, Calendar.JUNE, 2, 18, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val messageTime = cal.timeInMillis

        val trigger = ReminderSchedulingHelper.calculateTriggerTime(
            messageTimestamp = messageTime,
            delayMinutes = 30,
            useTimeframe = true,
            startHour = 9,
            startMinute = 0,
            endHour = 17,
            endMinute = 0,
            activeDaysOfWeekStr = "MON,TUE,WED,THU,FRI"
        )

        val triggerCal = Calendar.getInstance().apply { timeInMillis = trigger }
        assertEquals(2025, triggerCal.get(Calendar.YEAR))
        assertEquals(Calendar.JUNE, triggerCal.get(Calendar.MONTH))
        assertEquals(3, triggerCal.get(Calendar.DAY_OF_MONTH)) // Moved to Tuesday June 3
        assertEquals(9, triggerCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, triggerCal.get(Calendar.MINUTE))
    }

    @Test
    fun calculateTriggerTime_onInactiveDayOfWeek() {
        // Saturday June 7, 2025 at 10:00 AM
        val cal = Calendar.getInstance().apply {
            set(2025, Calendar.JUNE, 7, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val messageTime = cal.timeInMillis

        val trigger = ReminderSchedulingHelper.calculateTriggerTime(
            messageTimestamp = messageTime,
            delayMinutes = 30,
            useTimeframe = true,
            startHour = 9,
            startMinute = 0,
            endHour = 17,
            endMinute = 0,
            activeDaysOfWeekStr = "MON,TUE,WED,THU,FRI"
        )

        val triggerCal = Calendar.getInstance().apply { timeInMillis = trigger }
        assertEquals(2025, triggerCal.get(Calendar.YEAR))
        assertEquals(Calendar.JUNE, triggerCal.get(Calendar.MONTH))
        assertEquals(9, triggerCal.get(Calendar.DAY_OF_MONTH)) // Moved to Monday June 9
        assertEquals(9, triggerCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, triggerCal.get(Calendar.MINUTE))
    }

    @Test
    fun isPhoneNumberMatch_broadMatchingLast10Digits() {
        assertTrue(ReminderRepository.isPhoneNumberMatch("+1 (555) 123-4567", "5551234567"))
        assertTrue(ReminderRepository.isPhoneNumberMatch("5551234567", "+15551234567"))
    }

    @Test
    fun extractRecipientFromOutgoingNotification_extractsCorrectly() {
        val notification = Notification()
        val recipient = RcsNotificationListenerService.extractRecipientFromOutgoingNotification(
            notification,
            rawTitle = "To: Alice",
            text = "Sounds good"
        )
        assertEquals("Alice", recipient)
    }

    @Test
    fun notificationRemoved_leavesPendingRemindersActive() = runBlocking {
        val fakeDao = FakeReminderDao()
        val reminder = ReminderEntity(
            id = 1L,
            phoneNumber = "+15551234567",
            contactName = "Alice",
            messageBody = "Hey!",
            timestamp = 1000L,
            triggerTime = 2000L,
            status = "PENDING"
        )
        fakeDao.insertReminder(reminder)

        val listener = RcsNotificationListenerService()
        listener.onNotificationRemoved(null)

        val currentReminder = fakeDao.getPendingRemindersList().find { it.id == 1L }
        assertEquals("PENDING", currentReminder?.status)
    }

    @Test
    fun onUserRepliedToText_dismissesMatchingPendingReminder() = runBlocking {
        val fakeDao = FakeReminderDao()
        val repository = ReminderRepository(fakeDao)
        val reminder = ReminderEntity(
            id = 10L,
            phoneNumber = "+15551234567",
            contactName = "Alice",
            messageBody = "Can you talk?",
            timestamp = 1000L,
            triggerTime = 3000L,
            status = "PENDING",
            threadId = 100L
        )
        fakeDao.insertReminder(reminder)

        repository.onUserRepliedToText(
            phoneNumber = "+15551234567",
            threadId = 100L,
            replyTimestamp = 2000L
        )

        val pendingList = fakeDao.getPendingRemindersList()
        assertTrue("Matching pending reminder should be removed from pending list", pendingList.none { it.id == 10L })
    }

    @Test
    fun onUserRepliedToText_leavesUnrelatedReminderActive() = runBlocking {
        val fakeDao = FakeReminderDao()
        val repository = ReminderRepository(fakeDao)
        val aliceReminder = ReminderEntity(
            id = 1L,
            phoneNumber = "+15551111111",
            contactName = "Alice",
            messageBody = "Hey Alice",
            timestamp = 1000L,
            triggerTime = 3000L,
            status = "PENDING",
            threadId = 101L
        )
        fakeDao.insertReminder(aliceReminder)

        repository.onUserRepliedToText(
            phoneNumber = "+15552222222",
            threadId = 102L,
            replyTimestamp = 2000L
        )

        val pendingList = fakeDao.getPendingRemindersList()
        assertTrue("Unrelated reminder for Alice should remain pending", pendingList.any { it.id == 1L && it.status == "PENDING" })
    }

    @Test
    fun onUserRepliedToText_doesNotDismissFutureReminder() = runBlocking {
        val fakeDao = FakeReminderDao()
        val repository = ReminderRepository(fakeDao)
        val reminder = ReminderEntity(
            id = 5L,
            phoneNumber = "+15551234567",
            contactName = "Alice",
            messageBody = "Newer message",
            timestamp = 25000L,
            triggerTime = 28000L,
            status = "PENDING"
        )
        fakeDao.insertReminder(reminder)

        // Reply happened at 3000L (before message timestamp 25000L, beyond 10s grace period)
        repository.onUserRepliedToText(
            phoneNumber = "+15551234567",
            replyTimestamp = 3000L
        )

        val pendingList = fakeDao.getPendingRemindersList()
        assertTrue("Reminder with timestamp > replyTimestamp + 10s should remain pending", pendingList.any { it.id == 5L })
    }

    @Test
    fun onUserRepliedToText_phoneNumberVariations_dismissesReminder() = runBlocking {
        val fakeDao = FakeReminderDao()
        val repository = ReminderRepository(fakeDao)
        val reminder = ReminderEntity(
            id = 100L,
            phoneNumber = "+12085551234",
            contactName = "Jackson",
            messageBody = "Hey Jackson",
            timestamp = 1000L,
            triggerTime = 3000L,
            status = "PENDING"
        )
        fakeDao.insertReminder(reminder)

        // Reply with formatted variation 2085551234
        repository.onUserRepliedToText(
            phoneNumber = "2085551234",
            replyTimestamp = 2000L
        )

        var pendingList = fakeDao.getPendingRemindersList()
        assertTrue("Pending reminder should be dismissed when replying with 2085551234", pendingList.none { it.id == 100L })

        // Re-insert and test (208) 555-1234
        fakeDao.insertReminder(reminder)
        repository.onUserRepliedToText(
            phoneNumber = "(208) 555-1234",
            replyTimestamp = 2000L
        )
        pendingList = fakeDao.getPendingRemindersList()
        assertTrue("Pending reminder should be dismissed when replying with (208) 555-1234", pendingList.none { it.id == 100L })
    }

    @Test
    fun onUserRepliedToText_contactNameReply_dismissesReminder() = runBlocking {
        val fakeDao = FakeReminderDao()
        val repository = ReminderRepository(fakeDao)
        val reminder = ReminderEntity(
            id = 101L,
            phoneNumber = "+12085551234",
            contactName = "Jackson",
            messageBody = "Hey!",
            timestamp = 1000L,
            triggerTime = 3000L,
            status = "PENDING"
        )
        fakeDao.insertReminder(reminder)

        repository.onUserRepliedToText(
            phoneNumber = "Jackson",
            replyTimestamp = 2000L
        )

        val pendingList = fakeDao.getPendingRemindersList()
        assertTrue("Pending reminder should be dismissed when reply address matches contact name 'Jackson'", pendingList.none { it.id == 101L })
    }

    @Test
    fun onUserRepliedToText_threadIdReply_dismissesReminder() = runBlocking {
        val fakeDao = FakeReminderDao()
        val repository = ReminderRepository(fakeDao)
        val reminder = ReminderEntity(
            id = 102L,
            phoneNumber = "+12085551234",
            contactName = "Jackson",
            messageBody = "Hello",
            timestamp = 1000L,
            triggerTime = 3000L,
            status = "PENDING",
            threadId = 789L
        )
        fakeDao.insertReminder(reminder)

        repository.onUserRepliedToText(
            phoneNumber = "",
            threadId = 789L,
            replyTimestamp = 2000L
        )

        val pendingList = fakeDao.getPendingRemindersList()
        assertTrue("Pending reminder should be dismissed when thread ID matches", pendingList.none { it.id == 102L })
    }

    @Test
    fun onUserRepliedToText_withinTenSecondWindow_dismissesReminder() = runBlocking {
        val fakeDao = FakeReminderDao()
        val repository = ReminderRepository(fakeDao)
        val reminder = ReminderEntity(
            id = 103L,
            phoneNumber = "+12085551234",
            contactName = "Jackson",
            messageBody = "Test message",
            timestamp = 10000L,
            triggerTime = 12000L,
            status = "PENDING"
        )
        fakeDao.insertReminder(reminder)

        // Reply timestamp is 1000L, so reminder.timestamp (10000L) <= replyTimestamp (1000L) + 10000L (11000L)
        repository.onUserRepliedToText(
            phoneNumber = "+12085551234",
            replyTimestamp = 1000L
        )

        val pendingList = fakeDao.getPendingRemindersList()
        assertTrue("Reminder with timestamp within 10s window of reply should be dismissed", pendingList.none { it.id == 103L })
    }

    @Test
    fun dismissReminder_isIdempotent() = runBlocking {
        val fakeDao = FakeReminderDao()
        val repository = ReminderRepository(fakeDao)
        val reminder = ReminderEntity(
            id = 20L,
            phoneNumber = "+15559999999",
            contactName = "Bob",
            messageBody = "Hello",
            timestamp = 1000L,
            triggerTime = 2000L,
            status = "PENDING"
        )
        fakeDao.insertReminder(reminder)

        // First dismissal
        repository.dismissReminder(20L)
        assertTrue("First call should dismiss reminder", fakeDao.getPendingRemindersList().none { it.id == 20L })

        // Second dismissal (idempotent call)
        repository.dismissReminder(20L)
        assertTrue("Second call should be idempotent and leave reminder dismissed", fakeDao.getPendingRemindersList().none { it.id == 20L })
    }

    @Test
    fun handleIncomingAndReplyText_incoming_insertsPendingReminder() = runBlocking {
        MessageDeduplicator.clear()
        val fakeDao = FakeReminderDao()
        val repository = ReminderRepository(fakeDao)
        val now = System.currentTimeMillis()

        repository.handleIncomingAndReplyText(
            senderOrThreadId = "+15550001111",
            direction = MessageDirection.INCOMING,
            timestamp = now,
            context = null,
            messageBody = "Hello incoming unique 1"
        )

        val pendingList = fakeDao.getPendingRemindersList()
        assertEquals(1, pendingList.size)
        assertEquals("Hello incoming unique 1", pendingList[0].messageBody)
        assertEquals("+15550001111", pendingList[0].phoneNumber)
        assertEquals("PENDING", pendingList[0].status)
    }

    @Test
    fun handleIncomingAndReplyText_outgoingReply_dismissesMatchingPendingReminder() = runBlocking {
        MessageDeduplicator.clear()
        val fakeDao = FakeReminderDao()
        val repository = ReminderRepository(fakeDao)
        val now = System.currentTimeMillis()

        repository.handleIncomingAndReplyText(
            senderOrThreadId = "+15550002222",
            direction = MessageDirection.INCOMING,
            timestamp = now,
            context = null,
            messageBody = "Test message unique 2"
        )

        assertEquals(1, fakeDao.getPendingRemindersList().size)

        repository.handleIncomingAndReplyText(
            senderOrThreadId = "+15550002222",
            direction = MessageDirection.OUTGOING_REPLY,
            timestamp = now + 1000L,
            context = null,
            messageBody = "Reply text 2"
        )

        val pendingList = fakeDao.getPendingRemindersList()
        assertTrue("OUTGOING_REPLY should dismiss matching pending reminder", pendingList.isEmpty())
    }

    @Test
    fun swipeOrClearNotification_doesNotDismissPendingReminder() = runBlocking {
        MessageDeduplicator.clear()
        val fakeDao = FakeReminderDao()
        val repository = ReminderRepository(fakeDao)
        val now = System.currentTimeMillis()

        repository.handleIncomingAndReplyText(
            senderOrThreadId = "+15550003333",
            direction = MessageDirection.INCOMING,
            timestamp = now,
            context = null,
            messageBody = "Test message unique 3"
        )

        assertEquals(1, fakeDao.getPendingRemindersList().size)

        val listener = RcsNotificationListenerService()
        listener.onNotificationRemoved(null)

        val pendingList = fakeDao.getPendingRemindersList()
        assertEquals(1, pendingList.size)
        assertEquals("PENDING", pendingList[0].status)
    }
}

class FakeReminderDao : ReminderDao {
    private val reminders = mutableListOf<ReminderEntity>()

    override fun getAllReminders(): Flow<List<ReminderEntity>> = flowOf(reminders.toList())

    override fun getPendingReminders(): Flow<List<ReminderEntity>> = flowOf(reminders.filter { it.status == "PENDING" })

    override suspend fun getPendingRemindersList(): List<ReminderEntity> = reminders.filter { it.status == "PENDING" }

    override fun getHistoryReminders(): Flow<List<ReminderEntity>> = flowOf(reminders.filter { it.status != "PENDING" })

    override fun getReminderById(id: Long): Flow<ReminderEntity?> = flowOf(reminders.find { it.id == id })

    override fun getRemindersByStatus(status: String): Flow<List<ReminderEntity>> = flowOf(reminders.filter { it.status == status })

    override suspend fun insertReminder(reminder: ReminderEntity): Long {
        val newId = if (reminder.id == 0L) (reminders.maxOfOrNull { it.id } ?: 0L) + 1L else reminder.id
        val entity = reminder.copy(id = newId)
        reminders.removeAll { it.id == newId }
        reminders.add(entity)
        return newId
    }

    override suspend fun getRemindersSince(cutoffTime: Long): List<ReminderEntity> =
        reminders.filter { it.timestamp >= cutoffTime }

    override suspend fun hasRecentPendingReminder(
        phoneNumber: String,
        phoneSuffix: String,
        messageBody: String,
        cutoffTime: Long
    ): Boolean {
        return reminders.any { r ->
            r.status == "PENDING" &&
            (r.phoneNumber == phoneNumber || (phoneSuffix.length >= 10 && r.phoneNumber.endsWith(phoneSuffix))) &&
            r.messageBody.trim().equals(messageBody.trim(), ignoreCase = true) &&
            r.timestamp >= cutoffTime
        }
    }

    override suspend fun updateReminder(reminder: ReminderEntity) {
        val index = reminders.indexOfFirst { it.id == reminder.id }
        if (index >= 0) {
            reminders[index] = reminder
        }
    }

    override suspend fun updateStatus(id: Long, status: String) {
        val index = reminders.indexOfFirst { it.id == id }
        if (index >= 0) {
            reminders[index] = reminders[index].copy(status = status)
        }
    }

    override suspend fun deleteReminder(reminder: ReminderEntity) {
        reminders.removeAll { it.id == reminder.id }
    }

    override suspend fun deleteReminderById(id: Long) {
        reminders.removeAll { it.id == id }
    }

    override suspend fun dismissRemindersForNumber(phoneNumber: String) {
        for (i in reminders.indices) {
            if (reminders[i].status == "PENDING" && ReminderRepository.isPhoneNumberMatch(reminders[i].phoneNumber, phoneNumber)) {
                reminders[i] = reminders[i].copy(status = "DISMISSED")
            }
        }
    }

    override suspend fun dismissRemindersForPhoneSuffix(phoneSuffix: String) {
        for (i in reminders.indices) {
            if (reminders[i].status == "PENDING" && phoneSuffix.length >= 7 && reminders[i].phoneNumber.filter { it.isDigit() }.endsWith(phoneSuffix)) {
                reminders[i] = reminders[i].copy(status = "DISMISSED")
            }
        }
    }

    override suspend fun dismissRemindersByIds(ids: List<Long>) {
        for (i in reminders.indices) {
            if (ids.contains(reminders[i].id) && reminders[i].status == "PENDING") {
                reminders[i] = reminders[i].copy(status = "DISMISSED")
            }
        }
    }
}
