package com.shiftreminder.app

import android.app.backup.BackupAgentHelper
import android.content.Context
import java.io.File

// Only Android restore sets this flag. An in-place upgrade keeps the active schedule.
internal val Context.restoreMarker
    get() = File(noBackupFilesDir, "confirm-restored-schedule")

class ScheduleBackupAgent : BackupAgentHelper() {
    override fun onRestoreFinished() {
        super.onRestoreFinished()
        restoreMarker.createNewFile()
    }
}
