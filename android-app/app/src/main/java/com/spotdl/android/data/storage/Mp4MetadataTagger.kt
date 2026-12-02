package com.spotdl.android.data.storage

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin MP4/M4A metadata atom writer (moov -> udta -> meta -> ilst)
 * supporting title, artist, album artist, album, genre, year, track number/total,
 * and embedded JPEG/PNG artwork, plus Android MediaStore export to Music/SpotDL.
 */
object Mp4MetadataTagger {

    private data class BoxHeader(
        val type: String,
        val offset: Int,
        val size: Int,
        val headerSize: Int,
    )

    fun embedM4aTags(
        file: File,
        title: String,
        artist: String,
        album: String,
        albumArtist: String = "",
        genre: String = "",
        year: String = "",
        trackNumber: Int? = null,
        trackCount: Int? = null,
        coverBytes: ByteArray? = null,
    ): Boolean {
        if (!file.isFile || !file.extension.equals("m4a", ignoreCase = true)) return false
        return try {
            val original = file.readBytes()
            val topBoxes = parseBoxes(original, 0, original.size)
            val moov = topBoxes.firstOrNull { it.type == "moov" } ?: return false
            val mdat = topBoxes.firstOrNull { it.type == "mdat" }

            val newUdta = buildUdtaBox(
                title = title,
                artist = artist,
                album = album,
                albumArtist = albumArtist.ifBlank { artist },
                genre = genre,
                year = year,
                trackNumber = trackNumber,
                trackCount = trackCount,
                coverBytes = coverBytes,
            )
            val moovChildren = parseBoxes(original, moov.offset + moov.headerSize, moov.offset + moov.size)

            val moovBodyOut = ByteArrayOutputStream()
            for (child in moovChildren) {
                if (child.type != "udta") {
                    moovBodyOut.write(original, child.offset, child.size)
                }
            }
            moovBodyOut.write(newUdta)
            val newMoovPayload = moovBodyOut.toByteArray()
            val newMoovSize = 8 + newMoovPayload.size
            val sizeDelta = newMoovSize - moov.size

            // If moov precedes mdat, shift any non-fragmented chunk offsets (stco / co64) by sizeDelta.
            // (For YouTube DASH fMP4 files, stco has 0 entries and moof uses default-base-is-moof,
            // so sidx + moof + mdat remain 100% valid after moov grows.)
            val adjustedPayload = if (mdat != null && moov.offset < mdat.offset && sizeDelta != 0) {
                val copy = newMoovPayload.copyOf()
                patchChunkOffsets(copy, 0, copy.size, sizeDelta.toLong())
                copy
            } else {
                newMoovPayload
            }

            val finalOut = ByteArrayOutputStream(original.size + sizeDelta.coerceAtLeast(0))
            finalOut.write(original, 0, moov.offset)
            finalOut.write(intToBe(newMoovSize))
            finalOut.write("moov".toByteArray(Charsets.ISO_8859_1))
            finalOut.write(adjustedPayload)
            val afterMoov = moov.offset + moov.size
            if (afterMoov < original.size) {
                finalOut.write(original, afterMoov, original.size - afterMoov)
            }

            val tmp = File(file.parentFile, "${file.name}.tagtmp")
            tmp.writeBytes(finalOut.toByteArray())
            if (!tmp.renameTo(file)) {
                file.writeBytes(tmp.readBytes())
                tmp.delete()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun exportToPublicMusic(
        context: Context,
        srcFile: File,
        title: String = "",
        artist: String = "",
        album: String = "",
        year: String = "",
        trackNumber: Int? = null,
        durationSecs: Long = 0L,
        mimeType: String = "audio/mp4",
    ) {
        if (!srcFile.isFile) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val relativePath = "${Environment.DIRECTORY_MUSIC}/SpotDL"
                val relPathSlash = "$relativePath/"

                // Avoid duplicate copies when re-downloading or fixing metadata
                runCatching {
                    resolver.delete(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        "${MediaStore.Audio.Media.DISPLAY_NAME}=? AND (${MediaStore.Audio.Media.RELATIVE_PATH}=? OR ${MediaStore.Audio.Media.RELATIVE_PATH}=?)",
                        arrayOf(srcFile.name, relativePath, relPathSlash),
                    )
                }

                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, srcFile.name)
                    put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                    put(MediaStore.Audio.Media.RELATIVE_PATH, relativePath)
                    put(MediaStore.Audio.Media.IS_MUSIC, 1)
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                    if (title.isNotBlank()) put(MediaStore.Audio.Media.TITLE, title)
                    if (artist.isNotBlank()) put(MediaStore.Audio.Media.ARTIST, artist)
                    if (album.isNotBlank()) put(MediaStore.Audio.Media.ALBUM, album)
                    year.toIntOrNull()?.let { put(MediaStore.Audio.Media.YEAR, it) }
                    if (trackNumber != null && trackNumber > 0) put(MediaStore.Audio.Media.TRACK, trackNumber)
                    if (durationSecs > 0L) put(MediaStore.Audio.Media.DURATION, durationSecs * 1000L)
                }
                val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { out ->
                        srcFile.inputStream().use { input -> input.copyTo(out) }
                    }
                    values.clear()
                    values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
            } else {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(srcFile.absolutePath),
                    arrayOf(mimeType),
                    null,
                )
            }
        } catch (_: Exception) {
            // Non-fatal; file remains safely in internal downloads library
        }
    }

    private fun parseBoxes(data: ByteArray, start: Int, end: Int): List<BoxHeader> {
        val result = mutableListOf<BoxHeader>()
        var pos = start
        while (pos + 8 <= end) {
            val size32 = readIntBe(data, pos)
            val type = String(data, pos + 4, 4, Charsets.ISO_8859_1)
            val (boxSize, hdrSize) = when (size32) {
                0 -> (end - pos) to 8
                1 -> {
                    if (pos + 16 > end) break
                    val size64 = readLongBe(data, pos + 8)
                    if (size64 > Int.MAX_VALUE) break
                    size64.toInt() to 16
                }
                else -> size32 to 8
            }
            if (boxSize < hdrSize || pos + boxSize > end) break
            result.add(BoxHeader(type, pos, boxSize, hdrSize))
            pos += boxSize
        }
        return result
    }

    private val containerTypes = setOf("trak", "mdia", "minf", "stbl", "edts", "dinf")

    private fun patchChunkOffsets(data: ByteArray, start: Int, end: Int, delta: Long) {
        val boxes = parseBoxes(data, start, end)
        for (b in boxes) {
            when (b.type) {
                "stco" -> {
                    val countPos = b.offset + b.headerSize + 4
                    if (countPos + 4 <= b.offset + b.size) {
                        val count = readIntBe(data, countPos)
                        var p = countPos + 4
                        repeat(count) {
                            if (p + 4 <= b.offset + b.size) {
                                val old = readIntBe(data, p).toLong() and 0xFFFFFFFFL
                                writeIntBe(data, p, (old + delta).toInt())
                                p += 4
                            }
                        }
                    }
                }
                "co64" -> {
                    val countPos = b.offset + b.headerSize + 4
                    if (countPos + 4 <= b.offset + b.size) {
                        val count = readIntBe(data, countPos)
                        var p = countPos + 4
                        repeat(count) {
                            if (p + 8 <= b.offset + b.size) {
                                val old = readLongBe(data, p)
                                writeLongBe(data, p, old + delta)
                                p += 8
                            }
                        }
                    }
                }
                else -> if (b.type in containerTypes) {
                    patchChunkOffsets(data, b.offset + b.headerSize, b.offset + b.size, delta)
                }
            }
        }
    }

    private fun buildUdtaBox(
        title: String,
        artist: String,
        album: String,
        albumArtist: String,
        genre: String,
        year: String,
        trackNumber: Int?,
        trackCount: Int?,
        coverBytes: ByteArray?,
    ): ByteArray {
        val ilstBody = ByteArrayOutputStream()
        if (title.isNotBlank()) ilstBody.write(buildTextAtom("\u00A9nam", title))
        if (artist.isNotBlank()) ilstBody.write(buildTextAtom("\u00A9ART", artist))
        if (albumArtist.isNotBlank()) ilstBody.write(buildTextAtom("aART", albumArtist))
        if (album.isNotBlank()) ilstBody.write(buildTextAtom("\u00A9alb", album))
        if (genre.isNotBlank()) ilstBody.write(buildTextAtom("\u00A9gen", genre))
        if (year.isNotBlank()) ilstBody.write(buildTextAtom("\u00A9day", year))
        if (trackNumber != null && trackNumber > 0) {
            val total = (trackCount ?: 0).coerceAtLeast(0)
            val trknData = ByteArray(8)
            trknData[2] = ((trackNumber shr 8) and 0xFF).toByte()
            trknData[3] = (trackNumber and 0xFF).toByte()
            trknData[4] = ((total shr 8) and 0xFF).toByte()
            trknData[5] = (total and 0xFF).toByte()
            ilstBody.write(buildDataAtom("trkn", 0, trknData))
        }
        if (coverBytes != null && coverBytes.isNotEmpty()) {
            val isPng = coverBytes.size >= 4 &&
                coverBytes[0] == 0x89.toByte() &&
                coverBytes[1] == 'P'.code.toByte() &&
                coverBytes[2] == 'N'.code.toByte() &&
                coverBytes[3] == 'G'.code.toByte()
            ilstBody.write(buildDataAtom("covr", if (isPng) 14 else 13, coverBytes))
        }

        val ilst = wrapBox("ilst", ilstBody.toByteArray())
        val hdlrPayload = ByteArrayOutputStream().apply {
            write(ByteArray(8)) // version/flags + pre_defined
            write("mdir".toByteArray(Charsets.ISO_8859_1))
            write("appl".toByteArray(Charsets.ISO_8859_1))
            write(ByteArray(9)) // reserved + empty null-terminated name
        }.toByteArray()
        val hdlr = wrapBox("hdlr", hdlrPayload)

        val metaPayload = ByteArrayOutputStream().apply {
            write(ByteArray(4)) // fullbox version/flags = 0
            write(hdlr)
            write(ilst)
        }.toByteArray()
        val meta = wrapBox("meta", metaPayload)
        return wrapBox("udta", meta)
    }

    private fun buildTextAtom(atomType: String, value: String): ByteArray =
        buildDataAtom(atomType, 1, value.toByteArray(Charsets.UTF_8))

    private fun buildDataAtom(atomType: String, typeIndicator: Int, payload: ByteArray): ByteArray {
        val dataPayload = ByteArrayOutputStream(8 + payload.size).apply {
            write(intToBe(typeIndicator))
            write(ByteArray(4)) // locale
            write(payload)
        }.toByteArray()
        return wrapBox(atomType, wrapBox("data", dataPayload))
    }

    private fun wrapBox(type: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(8 + payload.size)
        out.write(intToBe(8 + payload.size))
        out.write(type.toByteArray(Charsets.ISO_8859_1))
        out.write(payload)
        return out.toByteArray()
    }

    private fun intToBe(v: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(v).array()

    private fun readIntBe(b: ByteArray, offset: Int): Int =
        ByteBuffer.wrap(b, offset, 4).order(ByteOrder.BIG_ENDIAN).int

    private fun readLongBe(b: ByteArray, offset: Int): Long =
        ByteBuffer.wrap(b, offset, 8).order(ByteOrder.BIG_ENDIAN).long

    private fun writeIntBe(b: ByteArray, offset: Int, value: Int) {
        ByteBuffer.wrap(b, offset, 4).order(ByteOrder.BIG_ENDIAN).putInt(value)
    }

    private fun writeLongBe(b: ByteArray, offset: Int, value: Long) {
        ByteBuffer.wrap(b, offset, 8).order(ByteOrder.BIG_ENDIAN).putLong(value)
    }
}
