package dev.orbit.android.data

/**
 * Wrappers for the v1.1 core API (PROTOCOL.md §6b): live frames and file offers with purpose /
 * targetDir. Kept in one place so feature code does not depend on binding details.
 */
object CoreX {
    const val CHANNEL_SCREEN = 1

    /** Sends a latest-wins live frame on [channel]. Returns false if not sent. */
    fun sendFrame(deviceId: String, channel: Int, data: ByteArray): Boolean =
        OrbitRepository.call("Frame", quiet = true) { it.sendFrame(deviceId, channel.toUByte(), data) } != null

    /** Sends a file with an optional purpose ("screenshot" | "photo" | "fs" | "share") and target folder. */
    fun sendFileWithOptions(deviceId: String, path: String, purpose: String?, targetDir: String?): String? =
        OrbitRepository.call("Send file", quiet = true) { it.sendFileWithOptions(deviceId, path, purpose, targetDir) }
            ?.also { OrbitRepository.touch(deviceId) }
}
