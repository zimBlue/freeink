package com.freeink.app.ble

import java.io.InputStream

internal object FirmwareProtocol {
    const val INFO = 0x10
    const val ENTER_BOOT = 0x11
    const val BEGIN = 0x12
    const val DATA = 0x13
    const val END = 0x14
    const val BEGIN_FAST = 0x16
    const val FLUSH = 0x17
    const val STATUS_CRC = 0x03
    const val STATUS_STATE = 0x05
}

data class FirmwareDeviceInfo(
    val boardId: Int,
    val versionCode: Long,
    val inBootloader: Boolean,
    val imageConfirmed: Boolean,
    val supportsFastUpdate: Boolean,
    val maxImageSize: Long,
) {
    companion object {
        internal fun parse(payload: ByteArray): FirmwareDeviceInfo {
            check(payload.size >= 14) { "固件信息响应不完整" }
            val protocol = payload[0].toInt() and 0xFF
            check(protocol == 1) { "不支持该设备的固件更新协议（$protocol）" }
            val mode = payload[1].toInt() and 0xFF
            check(mode in 0..1) { "设备返回了未知的固件模式" }
            val flags = payload[3].toInt() and 0xFF
            return FirmwareDeviceInfo(
                boardId = payload[2].toInt() and 0xFF,
                versionCode = FreeInkProtocol.readU32(payload, 4),
                inBootloader = mode == 1,
                imageConfirmed = mode == 0 && (flags and 0x05) == 0x05,
                supportsFastUpdate = (flags and 0x08) != 0,
                maxImageSize = FreeInkProtocol.readU32(payload, 10),
            )
        }
    }
}

class FirmwareImage private constructor(
    val boardId: Int,
    val versionCode: Long,
    internal val bytes: ByteArray,
) {
    val size: Int get() = bytes.size
    val boardName: String get() = "ZKC${boardId}V"
    internal val crc32 = FreeInkProtocol.crc32(bytes)

    fun checkFor(device: FirmwareDeviceInfo) {
        require(boardId == device.boardId) {
            "固件适用于 $boardName，当前设备板型为 ZKC${device.boardId}V。"
        }
        require(size <= device.maxImageSize) { "固件超过设备允许的大小" }
    }

    companion object {
        internal const val APP_ADDRESS = 0x434000L
        internal const val MAX_SIZE = 0x42000
        private const val IDENTITY_OFFSET = 0x100
        private const val IDENTITY_MAGIC = 0x50504146L

        fun read(input: InputStream): FirmwareImage {
            val bytes = ByteArray(MAX_SIZE + 1)
            var size = 0
            while (size < bytes.size) {
                val count = input.read(bytes, size, bytes.size - size)
                if (count < 0) break
                size += count
            }
            require(size in IDENTITY_OFFSET + 12..MAX_SIZE && size % 4 == 0) {
                "固件文件大小不正确，请选择对应板型的 *_app.bin。"
            }
            val stack = FreeInkProtocol.readU32(bytes, 0)
            val entry = FreeInkProtocol.readU32(bytes, 4)
            val vectorBase = FreeInkProtocol.readU32(bytes, 36)
            require(stack in 0x20000001L..0x20013EA0L && stack % 8 == 0L &&
                (entry and 1) != 0L && (entry - 1) in APP_ADDRESS until APP_ADDRESS + size &&
                vectorBase == APP_ADDRESS &&
                FreeInkProtocol.readU32(bytes, IDENTITY_OFFSET) == IDENTITY_MAGIC
            ) {
                "无法识别此 OTA 镜像，请选择对应板型的 *_app.bin。"
            }
            val board = FreeInkProtocol.readU32(bytes, IDENTITY_OFFSET + 4)
            val version = FreeInkProtocol.readU32(bytes, IDENTITY_OFFSET + 8)
            require(board == 21L || board == 42L) { "固件文件的板型不受支持" }
            require(version != 0L) { "固件文件的版本号无效" }
            return FirmwareImage(board.toInt(), version, bytes.copyOf(size))
        }
    }
}

internal class FirmwareTransfer(
    private val request: suspend (Int, ByteArray) -> FreeInkProtocol.Reply,
    private val writeData: (suspend (ByteArray) -> Unit)?,
) {
    suspend fun write(image: FirmwareImage, boot: FirmwareDeviceInfo, onProgress: (Int) -> Unit) {
        check(boot.inBootloader) { "设备尚未进入固件更新模式" }
        image.checkFor(boot)
        val begin = byteArrayOf(image.boardId.toByte()) +
            FreeInkProtocol.u32(image.versionCode) +
            FreeInkProtocol.u32(image.size.toLong()) +
            FreeInkProtocol.u32(image.crc32)
        if (boot.supportsFastUpdate && writeData != null) {
            writeFast(image.bytes, begin, writeData, onProgress)
        } else {
            writeLegacy(image.bytes, begin, onProgress)
        }
    }

    private suspend fun writeLegacy(bytes: ByteArray, begin: ByteArray, onProgress: (Int) -> Unit) {
        val parameters = request(FirmwareProtocol.BEGIN, begin).requireOk().payload
        val chunkSize = readChunkSize(parameters, 236)
        var offset = 0
        while (offset < bytes.size) {
            val end = (offset + chunkSize).coerceAtMost(bytes.size)
            val reply = requestWithRetry(FirmwareProtocol.DATA, packet(bytes, offset, end))
            check(acknowledgedOffset(reply.requireOk()) == end) { "设备确认的固件写入位置不正确" }
            offset = end
            onProgress(offset)
        }
    }

    private suspend fun writeFast(
        bytes: ByteArray,
        begin: ByteArray,
        writeData: suspend (ByteArray) -> Unit,
        onProgress: (Int) -> Unit,
    ) {
        val parameters = request(FirmwareProtocol.BEGIN_FAST, begin).requireOk().payload
        val chunkSize = readChunkSize(parameters, 240)
        check(parameters.size >= 4) { "高速更新参数不完整" }
        val windowSize = FreeInkProtocol.readU16(parameters, 2)
        check(windowSize == 4096) { "不支持设备返回的固件写入窗口大小" }

        var start = 0
        while (start < bytes.size) {
            val end = (start + windowSize).coerceAtMost(bytes.size)
            val crc = FreeInkProtocol.crc32(bytes, start, end - start)
            val flush = FreeInkProtocol.u32(end.toLong()) + FreeInkProtocol.u32(crc)
            writeWindow(bytes, start, end, chunkSize, flush, writeData)
            start = end
            onProgress(end)
        }
    }

    private suspend fun writeWindow(
        bytes: ByteArray,
        start: Int,
        end: Int,
        chunkSize: Int,
        flush: ByteArray,
        writeData: suspend (ByteArray) -> Unit,
    ) {
        repeat(3) {
            var offset = start
            while (offset < end) {
                val next = (offset + chunkSize).coerceAtMost(end)
                writeData(packet(bytes, offset, next))
                offset = next
            }
            val reply = requestWithRetry(FirmwareProtocol.FLUSH, flush)
            val retryable = reply.status == FirmwareProtocol.STATUS_STATE ||
                reply.status == FirmwareProtocol.STATUS_CRC
            if (!retryable) reply.requireOk()
            val confirmed = acknowledgedOffset(reply)
            if (!retryable) {
                check(confirmed == end) { "设备确认的固件写入位置不正确" }
                return
            }
            // A partial window or a CRC mismatch resets the board's buffer to start.
            check(confirmed == start) { "设备返回的固件重传位置不正确" }
        }
        error("固件数据重传后仍未通过校验")
    }

    private suspend fun requestWithRetry(opcode: Int, payload: ByteArray): FreeInkProtocol.Reply =
        try {
            request(opcode, payload)
        } catch (_: BleReplyTimeout) {
            // DATA and FLUSH are idempotent for the same payload after a lost acknowledgement.
            request(opcode, payload)
        }

    private fun readChunkSize(parameters: ByteArray, maximum: Int): Int {
        check(parameters.size >= 2) { "固件分包参数不完整" }
        val size = FreeInkProtocol.readU16(parameters, 0)
        check(size in 4..maximum && size % 4 == 0) { "固件分包大小无效" }
        return size
    }

    private fun packet(bytes: ByteArray, offset: Int, end: Int): ByteArray =
        FreeInkProtocol.u32(offset.toLong()) + bytes.copyOfRange(offset, end)

    private fun acknowledgedOffset(reply: FreeInkProtocol.Reply): Int {
        check(reply.payload.size >= 4) { "设备未返回固件写入位置" }
        val next = FreeInkProtocol.readU32(reply.payload, 0)
        check(next <= Int.MAX_VALUE) { "设备返回的固件写入位置无效" }
        return next.toInt()
    }
}
