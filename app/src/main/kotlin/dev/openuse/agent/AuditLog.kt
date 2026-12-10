package dev.openuse.agent

import java.io.File

/** One JSON line per tool call, allowed or not. Rotates once at 1 MB so the phone's storage is safe. */
class FileAuditLog(private val file: File) : AuditLog {
    @Synchronized
    override fun append(line: String) {
        if (file.length() > 1_000_000) file.renameTo(File(file.path + ".1"))
        file.appendText(line + "\n")
    }
}
