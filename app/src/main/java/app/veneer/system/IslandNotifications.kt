package app.veneer.system

import android.app.Notification
import android.app.PendingIntent
import android.graphics.Bitmap
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.os.BundleCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A button the island can show, which runs one of the notification's own actions. */
data class IslandButton(val label: String, val intent: PendingIntent)

/** Something lasting that the island keeps showing while it goes on. */
sealed class Ongoing {
    abstract val key: String
    abstract val app: String
    abstract val open: PendingIntent?

    /** A phone call: ringing ([incoming]), or going on since [since] (wall-clock time). */
    data class Call(
        override val key: String,
        override val app: String,
        val name: String,
        val incoming: Boolean,
        val since: Long?,
        val icon: Bitmap?,
        val buttons: List<IslandButton>,
        override val open: PendingIntent?,
    ) : Ongoing()

    /** A timer counting down to [endsAt] (wall-clock time). */
    data class Timer(
        override val key: String,
        override val app: String,
        val title: String,
        val endsAt: Long,
        val buttons: List<IslandButton>,
        override val open: PendingIntent?,
    ) : Ongoing()

    /** An alarm or a timer that's ringing now. */
    data class Alarm(
        override val key: String,
        override val app: String,
        val title: String,
        val text: String,
        val buttons: List<IslandButton>,
        override val open: PendingIntent?,
    ) : Ongoing()
}

/** Calls, timers and ringing alarms happening now, by notification key. Filled from notification access. */
object IslandOngoing {
    private val _items = MutableStateFlow<Map<String, Ongoing>>(emptyMap())
    val items: StateFlow<Map<String, Ongoing>> = _items.asStateFlow()

    fun put(item: Ongoing) = _items.update { it + (item.key to item) }
    fun remove(key: String) = _items.update { if (key in it) it - key else it }
    fun clear() {
        _items.value = emptyMap()
    }

    /** The one to show first: a ringing call, then a ringing alarm, an ongoing call, a timer. */
    fun mostImportant(items: Collection<Ongoing>): Ongoing? = items.minByOrNull {
        when (it) {
            is Ongoing.Call -> if (it.incoming) 0 else 2
            is Ongoing.Alarm -> 1
            is Ongoing.Timer -> 3
        }
    }
}

/** Reads what the island needs out of a notification. Pure, so it's tested without a phone. */
object IslandNotifications {
    // The CallStyle extras (Android 12+); read by name so older phones simply don't have them.
    private const val EXTRA_CALL_TYPE = "android.callType"
    private const val EXTRA_CALL_PERSON = "android.callPerson"
    private const val EXTRA_ANSWER_INTENT = "android.answerIntent"
    private const val EXTRA_DECLINE_INTENT = "android.declineIntent"
    private const val EXTRA_HANG_UP_INTENT = "android.hangUpIntent"
    private const val CALL_TYPE_INCOMING = 1
    private const val CALL_TYPE_ONGOING = 2
    private const val CALL_TYPE_SCREENING = 3

    /** Who a notification is from and what it says: for a chat, the last message and its sender. */
    fun titleAndText(n: Notification): Pair<String, String> {
        val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()
        val last = style?.messages?.lastOrNull()
        if (style != null && last != null) {
            val sender = last.person?.name?.toString()
            val conversation = style.conversationTitle?.toString()
            val title = when {
                conversation != null && sender != null && style.isGroupConversation -> "$sender · $conversation"
                sender != null -> sender
                else -> conversation ?: n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            }
            return title to last.text?.toString().orEmpty()
        }
        val extras = n.extras
        val title = (extras.getCharSequence(Notification.EXTRA_TITLE) ?: extras.getCharSequence(Notification.EXTRA_TITLE_BIG))?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_TEXT) ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString().orEmpty()
        return title to text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim()
    }

    private fun buttons(n: Notification): List<IslandButton> =
        n.actions.orEmpty().mapNotNull { a -> a.actionIntent?.let { IslandButton(a.title?.toString().orEmpty(), it) } }
            .filter { it.label.isNotBlank() }
            .take(3)

    /** A call notification as a call, or null if [n] isn't one. */
    fun call(key: String, app: String, n: Notification, icon: Bitmap?, now: Long = System.currentTimeMillis()): Ongoing.Call? {
        if (n.category != Notification.CATEGORY_CALL) return null
        val extras = n.extras
        val type = extras.getInt(EXTRA_CALL_TYPE, 0)
        val chronometer = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        val incoming = when (type) {
            CALL_TYPE_INCOMING, CALL_TYPE_SCREENING -> true
            CALL_TYPE_ONGOING -> false
            else -> n.fullScreenIntent != null && !chronometer
        }
        val person = if (Build.VERSION.SDK_INT >= 28) BundleCompat.getParcelable(extras, EXTRA_CALL_PERSON, android.app.Person::class.java)?.name?.toString() else null
        val name = person ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().ifBlank { "Call" }
        val styled = listOfNotNull(
            BundleCompat.getParcelable(extras, EXTRA_DECLINE_INTENT, PendingIntent::class.java)?.let { IslandButton("Decline", it) },
            BundleCompat.getParcelable(extras, EXTRA_HANG_UP_INTENT, PendingIntent::class.java)?.let { IslandButton("Hang up", it) },
            BundleCompat.getParcelable(extras, EXTRA_ANSWER_INTENT, PendingIntent::class.java)?.let { IslandButton("Answer", it) },
        )
        val since = if (!incoming && chronometer && n.`when` in 1..now) n.`when` else null
        return Ongoing.Call(key, app, name, incoming, since, icon, styled.ifEmpty { buttons(n) }, n.contentIntent)
    }

    /** A timer counting down (a chronometer counting toward a time still ahead), or null. */
    fun timer(key: String, app: String, n: Notification, now: Long = System.currentTimeMillis()): Ongoing.Timer? {
        val extras = n.extras
        val countdown = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) && extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
        if (!countdown || n.`when` <= now) return null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().ifBlank { "Timer" }
        return Ongoing.Timer(key, app, title, n.`when`, buttons(n), n.contentIntent)
    }

    /** A ringing alarm (or a timer that's done): an alarm notification that takes over the screen. Null otherwise. */
    fun alarm(key: String, app: String, n: Notification): Ongoing.Alarm? {
        if (n.category != Notification.CATEGORY_ALARM || n.fullScreenIntent == null) return null
        val (title, text) = titleAndText(n)
        return Ongoing.Alarm(key, app, title.ifBlank { "Alarm" }, text, buttons(n), n.contentIntent)
    }
}
