package com.shiftreminder.app

import android.content.Context
import androidx.room.Room
import com.google.gson.Gson
import java.net.URLDecoder
import java.time.*

data class Library(
    val boards: List<Board>,
    val activeId: String,
    val setup: Boolean = false,
    val restored: Boolean = false,
) {
    val needsSetup
        get() = isEmpty || restored

    val isEmpty
        get() = boards.isEmpty()

    val current
        get() = boards.first { it.id == activeId }

    fun put(board: Board, activate: Boolean = false): Library {
        val all =
            if (boards.any { it.id == board.id })
                boards.map { if (it.id == board.id) board else it }
            else boards + board
        return Library(
            all,
            if (activate || isEmpty) board.id else activeId,
            if (activate || isEmpty) false else setup,
            restored && !activate,
        )
    }
}

class ShiftStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("shift_store", Context.MODE_PRIVATE)

    private fun dao() =
        synchronized(lock) {
            (database
                    ?: Room.databaseBuilder(
                            context.applicationContext,
                            ScheduleDatabase::class.java,
                            "schedules.db",
                        )
                        .build()
                        .also { database = it })
                .boards()
        }

    fun load(): Library =
        synchronized(lock) {
            val rows = dao().read()
            val restored = context.restoreMarker.exists()
            // Provider row IDs are local to the old device. Keep legacy schedule preferences.
            if (restored && prefs.contains("calendar_event_refs")) {
                check(prefs.edit().remove("calendar_event_refs").commit())
            }
            if (rows.isEmpty()) {
                val legacy = migrate() ?: return@synchronized Library(emptyList(), "")
                return@synchronized legacy.copy(restored = restored).also { save(it) }
            }
            val active = rows.first { it.active }
            Library(
                rows.map { row ->
                    val b = gson.fromJson(row.data, Board::class.java)
                    if (
                        b.name == "原版倒班" &&
                            b.sequence == listOf("DAY", "NIGHT", REST, REST, "ADMIN")
                    )
                        b.copy(name = Template.ADMIN_ROTATION.title)
                    else b
                },
                active.id,
                active.showSetup,
                restored,
            )
        }

    // A second activity can still hold an earlier copy of all boards.
    fun saveIfCurrent(expected: Library, next: Library): Boolean =
        synchronized(lock) {
            if (load() != expected) return@synchronized false
            save(next)
            true
        }

    fun save(library: Library) =
        synchronized(lock) {
            require(library.boards.count { it.id == library.activeId } == 1)
            dao()
                .save(
                    library.boards.map { board ->
                        ScheduleDatabase.Record().apply {
                            id = board.id
                            data = gson.toJson(board)
                            active = board.id == library.activeId
                            showSetup = library.setup
                        }
                    }
                )
            if (!library.restored && context.restoreMarker.exists())
                check(context.restoreMarker.delete())
        }

    private fun migrate(): Library? {
        // Calendar sync metadata alone must never create a sample schedule.
        val values = prefs.all
        if (values.isEmpty()) return null
        val date = runCatching { LocalDate.parse(values["start_date"] as? String) }.getOrNull()
        val original = Template.ADMIN_ROTATION.create(date ?: LocalDate.now())
        fun time(key: String) =
            runCatching { LocalTime.parse(prefs.getString(key, null)).format(timeFormatter) }
                .getOrNull()
        val types =
            original.duties.map { duty ->
                val custom =
                    (values["custom_alarms_${duty.id}"] as? String)
                        .orEmpty()
                        .split("|")
                        .mapNotNull {
                            val parts = it.split("~")
                            if (parts.size != 3) return@mapNotNull null
                            runCatching {
                                    Bell(
                                        URLDecoder.decode(parts[1], "UTF-8"),
                                        LocalTime.parse(parts[2]).format(timeFormatter),
                                        parts[0],
                                    )
                                }
                                .getOrNull()
                        }
                duty.copy(
                    wake = time("wake_alarm_${duty.id}"),
                    punch = time("punch_alarm_${duty.id}"),
                    alarms = custom,
                )
            }
        val cycle =
            (values["pattern"] as? String).orEmpty().split(",").filter { key ->
                types.any { it.id == key }
            }
        val changes =
            (values["overrides"] as? String)
                .orEmpty()
                .split("|")
                .mapNotNull {
                    val parts = it.split("=")
                    if (parts.size != 2) return@mapNotNull null
                    runCatching {
                            LocalDate.parse(parts[0]).toString() to
                                Change(types.first { t -> t.id == parts[1] })
                        }
                        .getOrNull()
                }
                .toMap()
        if (
            date == null &&
                cycle.isEmpty() &&
                changes.isEmpty() &&
                types.none { it.wake != null || it.punch != null || it.alarms.isNotEmpty() }
        )
            return null
        val board =
            original.copy(
                name = if (cycle.isEmpty() || cycle == original.sequence) original.name else "我的班表",
                sequence = cycle.ifEmpty { original.sequence },
                duties = types,
                changes = changes,
            )
        return Library(listOf(board), board.id, true)
    }

    fun scheduler(): ShiftScheduler? {
        val library = load()
        if (library.needsSetup) return null
        val year = LocalDate.now().year
        val repository = HolidayRepository(context)
        return ShiftScheduler(
            library.current,
            repository.cachedYear(year - 1) +
                repository.cachedYear(year) +
                repository.cachedYear(year + 1),
        )
    }

    companion object {
        private val lock = Any()
        private val gson = Gson()
        @Volatile private var database: ScheduleDatabase? = null
    }

    fun calendarEventRefs(): List<CalendarEventRef> {
        val saved = prefs.getString("calendar_event_refs", null).orEmpty()
        if (saved.isBlank()) return emptyList()
        return saved.split("|").mapNotNull { item ->
            val parts = item.split("=")
            if (parts.size != 2) return@mapNotNull null
            val id = parts[0].toLongOrNull() ?: return@mapNotNull null
            val date =
                runCatching { LocalDate.parse(parts[1]) }.getOrNull() ?: return@mapNotNull null
            CalendarEventRef(id, date)
        }
    }

    fun replaceRefs(removed: Set<Long>, created: List<CalendarEventRef>) {
        val refs = calendarEventRefs().filterNot { it.id in removed } + created
        val saved = refs.joinToString("|") { "${it.id}=${it.date}" }
        prefs.edit().putString("calendar_event_refs", saved).apply()
    }
}
